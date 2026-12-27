package io.github.nikhil914.pdfapp.editing.tools

import io.github.nikhil914.pdfapp.domain.AnnotationReply
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.Helvetica
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.NOTE_SIZE
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.domain.PdfQuad
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.callout
import io.github.nikhil914.pdfapp.domain.canMove
import io.github.nikhil914.pdfapp.domain.canResize
import io.github.nikhil914.pdfapp.domain.eraseInside
import io.github.nikhil914.pdfapp.domain.eraseStrokes
import io.github.nikhil914.pdfapp.domain.frame
import io.github.nikhil914.pdfapp.domain.isAt
import io.github.nikhil914.pdfapp.domain.moved
import io.github.nikhil914.pdfapp.domain.resized
import io.github.nikhil914.pdfapp.domain.textBoxHeight
import io.github.nikhil914.pdfapp.editing.AnnotationChange
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.EditAnnotations
import io.github.nikhil914.pdfapp.editing.exchange.importCommand
import io.github.nikhil914.pdfapp.editing.exchange.label
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the pointer is on a page, in page space. */
data class PagePosition(val page: Int, val point: PdfPoint, val geometry: PageGeometry, val pressure: Float = 1f)

/** What a press on the selected annotation takes hold of. */
sealed interface Grip {
    data object Body : Grip

    /** The corner at the given sides of the frame. */
    data class Corner(val right: Boolean, val top: Boolean) : Grip

    data object LineStart : Grip

    data object LineEnd : Grip

    data object CalloutTip : Grip
}

/** The handles of an annotation and where they are. */
fun PdfAnnotation.grips(): List<Pair<Grip, PdfPoint>> {
    val shape = shape
    if (!shape.canResize) return emptyList()
    if (shape is AnnotationShape.Line) return listOf(Grip.LineStart to shape.start, Grip.LineEnd to shape.end)
    val frame = frame
    val corners = listOf(false, true).flatMap { right ->
        listOf(false, true).map { top ->
            Grip.Corner(right, top) to PdfPoint(if (right) frame.right else frame.left, if (top) frame.top else frame.bottom)
        }
    }
    val tip = (shape as? AnnotationShape.TextBox)?.callout?.firstOrNull() ?: return corners
    return corners + (Grip.CalloutTip to tip)
}

/**
 * Turns presses, drags and choices into edits of one document. Every finished gesture is one step
 * in the editor's history. Used from the UI thread.
 */
class AnnotationTools(
    private val editor: DocumentEditor,
    private val now: () -> Long,
    private val newId: () -> String,
    /** The date and time as people here write it, for stamps. */
    private val dateText: () -> String,
    settings: ToolSettings = ToolSettings(),
    private val onSettings: (ToolSettings) -> Unit = {},
) {
    private sealed interface Gesture {
        class Draw(val start: PagePosition, val points: MutableList<InkPoint>) : Gesture

        class Erase(val page: Int) : Gesture

        class Adjust(val original: PdfAnnotation, val grip: Grip, val start: PdfPoint, val geometry: PageGeometry) : Gesture
    }

    private val mutableState = MutableStateFlow(ToolState(settings = settings))
    private var gesture: Gesture? = null
    private var lastInk: Pair<String, Long>? = null

    /** Something is being drawn, erased or moved, and [choose] would give it up. */
    val isBusy: Boolean get() = gesture != null

    val state: StateFlow<ToolState> = mutableState.asStateFlow()

    private val annotations get() = editor.state.value.annotations

    val selected: PdfAnnotation? get() = state.value.selected?.let(annotations::get)

    fun choose(tool: Tool?) {
        cancel()
        lastInk = null
        mutableState.update { it.copy(tool = tool, selected = null, open = null) }
    }

    fun change(settings: ToolSettings) {
        if (settings == state.value.settings) return
        mutableState.update { it.copy(settings = settings) }
        onSettings(settings)
    }

    /** Restyles the selected annotation, or what the current tool draws next. */
    fun setStyle(property: String, change: (AnnotationStyle) -> AnnotationStyle) {
        val target = selected
        if (target != null) {
            edit("Change style", target, "style-$property") { it.copy(style = change(it.style)) }
            return
        }
        val tool = state.value.tool ?: return
        val settings = state.value.settings
        change(settings.copy(styles = settings.styles + (tool to change(settings.style(tool)))))
        lastInk = null
    }

    fun setText(size: Float? = null, color: PdfColor? = null) {
        val target = selected
        val shape = target?.shape
        if (shape is AnnotationShape.TextBox) {
            edit("Change text", target, "text-${size != null}") {
                val next = shape.copy(fontSize = size ?: shape.fontSize, textColor = color ?: shape.textColor)
                it.copy(shape = fitted(next, it.contents, it.style))
            }
            return
        }
        val settings = state.value.settings
        change(settings.copy(fontSize = size ?: settings.fontSize, textColor = color ?: settings.textColor))
    }

    fun select(id: String?) = mutableState.update { it.copy(selected = id, open = null) }

    /** The topmost annotation at a tap. */
    fun at(position: PagePosition, reach: Float): PdfAnnotation? =
        annotations.on(position.page).lastOrNull { it.isAt(position.point, reach) }

    /** Handles a tap while reading. True when it meant an annotation. */
    fun tap(position: PagePosition, reach: Float): Boolean {
        val hit = at(position, reach)
        if (hit == null) {
            val had = state.value.selected != null
            select(null)
            return had
        }
        val again = state.value.selected == hit.id
        mutableState.update { it.copy(selected = hit.id, open = hit.id.takeIf { _ -> again || hit.shape is AnnotationShape.Note }) }
        return true
    }

    fun openComment(id: String?) = mutableState.update { it.copy(open = id, selected = id ?: it.selected) }

    fun editText(annotation: PdfAnnotation) = mutableState.update { it.copy(textRequest = TextRequest(annotation, isNew = false)) }

    /**
     * Starts a gesture. False when the press means nothing to the tools and the page may scroll or
     * select text. [reach] is how far off a finger or mouse may be, in points.
     */
    fun press(position: PagePosition, reach: Float, eraser: Boolean = false): Boolean {
        if (!editor.state.value.canAnnotate) return false
        val tool = if (eraser) Tool.Eraser else state.value.tool
        when {
            tool == null -> {
                val target = selected?.takeIf { it.page == position.page } ?: return false
                val grip = target.grips().filter { distance(it.second, position.point) <= reach * GRIP_REACH }
                    .minByOrNull { distance(it.second, position.point) }?.first
                    ?: Grip.Body.takeIf { target.shape.canMove && isOver(target, position.point, reach) }
                    ?: return false
                gesture = Gesture.Adjust(target, grip, position.point, position.geometry)
            }
            tool.marksText -> return false
            tool == Tool.Eraser -> {
                gesture = Gesture.Erase(position.page)
                erase(position)
            }
            else -> {
                gesture = Gesture.Draw(position, arrayListOf(position.ink()))
                if (tool == Tool.Pen || tool == Tool.Brush) draw(position, false)
            }
        }
        return true
    }

    /** [constrain] keeps shapes square and lines at steps of 45 degrees. */
    fun drag(position: PagePosition, constrain: Boolean = false) {
        when (val running = gesture) {
            is Gesture.Draw -> draw(position, constrain)
            is Gesture.Erase -> erase(position)
            is Gesture.Adjust -> {
                val next = adjusted(running, position.point, constrain)
                mutableState.update { it.copy(changing = mapOf(next.id to next)) }
            }
            null -> Unit
        }
    }

    fun release() {
        val running = gesture ?: return
        val before = state.value
        cancel()
        when (running) {
            is Gesture.Draw -> finishDrawing(running, before.drawing)
            is Gesture.Erase -> commit("Erase", before.changing)
            is Gesture.Adjust -> commit(if (running.grip == Grip.Body) "Move" else "Resize", before.changing)
        }
    }

    /** Drops the running gesture, as when a second finger turns it into a pinch. */
    fun cancel() {
        gesture = null
        mutableState.update { it.copy(drawing = null, changing = emptyMap()) }
    }

    /** Marks a run of text. Each entry is a page and the boxes of its lines. */
    fun mark(kind: MarkupKind, runs: List<Triple<Int, PageGeometry, List<PdfRect>>>) {
        val tool = Tool.valueOf(kind.name)
        val style = state.value.settings.style(tool)
        val added = runs.filter { it.third.isNotEmpty() }.map { (page, geometry, rects) ->
            create(page, AnnotationShape.Markup(kind, rects.map { PdfQuad.of(it, geometry.rotation) }), style)
        }
        if (added.isNotEmpty()) editor.execute(EditAnnotations(tool.label, added.map { AnnotationChange(null, it) }))
    }

    fun submitText(text: String) {
        val request = state.value.textRequest ?: return
        mutableState.update { it.copy(textRequest = null) }
        val item = request.annotation
        if (text.isBlank()) {
            if (!request.isNew) delete(item.id)
            return
        }
        val shape = item.shape
        fun written(target: PdfAnnotation) = target.copy(
            contents = text.trimEnd(),
            shape = if (shape is AnnotationShape.TextBox) fitted(target.shape as AnnotationShape.TextBox, text.trimEnd(), target.style) else target.shape,
        )
        if (request.isNew) {
            add(written(item))
            select(item.id)
        } else {
            edit("Edit text", annotations[item.id] ?: return, change = ::written)
        }
    }

    fun cancelText() = mutableState.update { it.copy(textRequest = null) }

    fun setComment(id: String, text: String) {
        val item = annotations[id] ?: return
        if (item.contents != text) edit("Edit comment", item) { it.copy(contents = text) }
    }

    fun reply(id: String, text: String) {
        if (text.isBlank()) return
        val reply = AnnotationReply(newId(), state.value.settings.author, text.trim(), now())
        edit("Reply", annotations[id] ?: return) { it.copy(replies = it.replies + reply) }
    }

    fun deleteReply(id: String, reply: String) {
        edit("Delete reply", annotations[id] ?: return) { item -> item.copy(replies = item.replies.filter { it.id != reply }) }
    }

    fun delete(id: String) {
        val item = annotations[id] ?: return
        editor.execute(EditAnnotations("Delete ${item.shape.label.lowercase()}", listOf(AnnotationChange(item, null))))
        mutableState.update { state ->
            state.copy(selected = state.selected.takeIf { it != id }, open = state.open.takeIf { it != id })
        }
    }

    /** Adds annotations from another file as one step. False when they hold nothing new. */
    fun import(items: List<PdfAnnotation>, pageCount: Int): Boolean =
        importCommand(annotations, items, pageCount)?.let(editor::execute) ?: false

    private fun PagePosition.ink() = InkPoint(point.x, point.y, pressure)

    private fun distance(a: PdfPoint, b: PdfPoint) = hypot(a.x - b.x, a.y - b.y)

    /** Once selected, a shape can be dragged by its inside too. */
    private fun isOver(target: PdfAnnotation, point: PdfPoint, reach: Float): Boolean {
        if (target.shape is AnnotationShape.Line) return target.isAt(point, reach)
        val frame = target.frame
        return point.x in frame.left - reach..frame.right + reach && point.y in frame.bottom - reach..frame.top + reach
    }

    private fun create(page: Int, shape: AnnotationShape, style: AnnotationStyle, contents: String = ""): PdfAnnotation {
        val time = now()
        return PdfAnnotation(newId(), page, shape, style, contents, state.value.settings.author, time, time)
    }

    private fun add(item: PdfAnnotation) = editor.execute(EditAnnotations("Add ${item.shape.label.lowercase()}", listOf(AnnotationChange(null, item))))

    private fun edit(label: String, item: PdfAnnotation, mergeKey: String? = null, change: (PdfAnnotation) -> PdfAnnotation) {
        val next = change(item)
        if (next == item) return
        editor.execute(EditAnnotations(label, listOf(AnnotationChange(item, next.copy(modifiedAt = now()))), mergeKey))
    }

    private fun commit(label: String, changing: Map<String, PdfAnnotation?>) {
        val changes = changing.mapNotNull { (id, next) ->
            val before = annotations[id] ?: return@mapNotNull null
            if (next == before) null else AnnotationChange(before, next?.copy(modifiedAt = now()))
        }
        if (changes.isNotEmpty()) editor.execute(EditAnnotations(label, changes))
    }

    private fun draw(position: PagePosition, constrain: Boolean) {
        val running = gesture as? Gesture.Draw ?: return
        val tool = state.value.tool ?: return
        val start = running.start
        val point = position.point.within(start.geometry.box)
        if (tool == Tool.Pen || tool == Tool.Brush) {
            val last = running.points.last()
            if (hypot(point.x - last.x, point.y - last.y) >= MIN_STEP) {
                running.points += InkPoint(point.x, point.y, position.pressure)
            } else if (position.pressure > last.pressure) {
                running.points[running.points.lastIndex] = last.copy(pressure = position.pressure)
            }
        }
        val shape = shape(tool, running, point, constrain)
        mutableState.update { state ->
            val item = state.drawing?.copy(shape = shape) ?: create(start.page, shape, state.settings.style(tool))
            state.copy(drawing = item)
        }
    }

    private fun shape(tool: Tool, running: Gesture.Draw, end: PdfPoint, constrain: Boolean): AnnotationShape {
        val start = running.start.point.within(running.start.geometry.box)
        val turn = running.start.geometry.rotation
        val settings = state.value.settings
        return when (tool) {
            Tool.Pen, Tool.Brush -> {
                val points = if (constrain) listOf(running.points.first(), end.let { InkPoint(it.x, it.y) }) else running.points.toList()
                AnnotationShape.Ink(listOf(points), highlighter = tool == Tool.Brush)
            }
            Tool.Line, Tool.Arrow -> AnnotationShape.Line(start, if (constrain) snapped(start, end) else end, endArrow = tool == Tool.Arrow)
            Tool.Rectangle, Tool.Ellipse, Tool.Cloud -> AnnotationShape.Box(BoxKind.valueOf(tool.name), span(start, end, constrain))
            Tool.Text -> AnnotationShape.TextBox(span(start, end, false), settings.fontSize, settings.textColor, turn = turn)
            Tool.Callout -> {
                val box = calloutBox(start, end, running.start.geometry)
                AnnotationShape.TextBox(box, settings.fontSize, settings.textColor, callout(start, box), turn)
            }
            Tool.Note -> AnnotationShape.Note(notePlace(end, running.start.geometry), turn)
            else -> stamp(end, running.start.geometry)
        }
    }

    private fun finishDrawing(running: Gesture.Draw, drawn: PdfAnnotation?) {
        val tool = state.value.tool ?: return
        val start = running.start
        val style = state.value.settings.style(tool)
        // A tap draws nothing by itself but still places what has a size of its own.
        val shape = drawn?.shape ?: shape(tool, running, start.point, false)
        val item = drawn ?: create(start.page, shape, style)
        when (tool) {
            Tool.Pen, Tool.Brush -> addStroke(item)
            Tool.Line, Tool.Arrow -> {
                val line = shape as AnnotationShape.Line
                if (distance(line.start, line.end) >= MIN_SIZE) add(item)
            }
            Tool.Rectangle, Tool.Ellipse, Tool.Cloud -> {
                val rect = (shape as AnnotationShape.Box).rect
                if (rect.width >= MIN_SIZE && rect.height >= MIN_SIZE) add(item)
            }
            Tool.Text -> {
                val box = shape as AnnotationShape.TextBox
                val along = if (box.turn.swapsAxes) box.rect.height else box.rect.width
                val placed = if (along >= MIN_TEXT_WIDTH) box else box.copy(rect = defaultTextBox(start.point, start.geometry))
                mutableState.update { it.copy(textRequest = TextRequest(item.copy(shape = placed), isNew = true)) }
            }
            Tool.Callout -> mutableState.update { it.copy(textRequest = TextRequest(item, isNew = true)) }
            Tool.Note -> mutableState.update { it.copy(textRequest = TextRequest(item, isNew = true)) }
            Tool.Stamp -> {
                add(item.copy(style = AnnotationStyle(state.value.settings.stamp.color)))
                choose(null)
                select(item.id)
            }
            else -> Unit
        }
    }

    /** Strokes made in one go belong together, but each can be undone. */
    private fun addStroke(item: PdfAnnotation) {
        val time = now()
        val previous = lastInk?.takeIf { time - it.second < SAME_DRAWING }?.let { annotations[it.first] }
        val ink = item.shape as AnnotationShape.Ink
        val before = previous?.shape as? AnnotationShape.Ink
        if (previous != null && before != null && previous.page == item.page && previous.style == item.style && before.highlighter == ink.highlighter) {
            val joined = previous.copy(shape = before.copy(strokes = before.strokes + ink.strokes), modifiedAt = time)
            editor.execute(EditAnnotations("Draw", listOf(AnnotationChange(previous, joined))))
            lastInk = previous.id to time
        } else {
            editor.execute(EditAnnotations("Draw", listOf(AnnotationChange(null, item))))
            lastInk = item.id to time
        }
    }

    private fun erase(position: PagePosition) {
        val running = gesture as? Gesture.Erase ?: return
        val settings = state.value.settings
        val changing = state.value.changing.toMutableMap()
        for (item in annotations.on(running.page)) {
            if (item.shape !is AnnotationShape.Ink) continue
            val current = if (item.id in changing) changing[item.id] ?: continue else item
            val ink = current.shape as AnnotationShape.Ink
            val left = if (settings.eraseWholeStrokes || ink.highlighter) {
                ink.eraseStrokes(position.point, settings.eraserRadius, item.style.width)
            } else {
                ink.eraseInside(position.point, settings.eraserRadius + item.style.width / 2)
            }
            if (left !== ink) changing[item.id] = left?.let { current.copy(shape = it) }
        }
        mutableState.update { it.copy(changing = changing) }
    }

    private fun adjusted(running: Gesture.Adjust, to: PdfPoint, constrain: Boolean): PdfAnnotation {
        val item = running.original
        val page = running.geometry.box
        val frame = item.frame
        val point = to.within(page)
        val shape = item.shape
        val next = when (val grip = running.grip) {
            Grip.Body -> {
                // At least a corner stays on the page, so nothing gets lost.
                val dx = (to.x - running.start.x).between(page.left - frame.left, page.right - frame.right)
                val dy = (to.y - running.start.y).between(page.bottom - frame.bottom, page.top - frame.top)
                shape.moved(dx, dy)
            }
            is Grip.Corner -> {
                val fixed = PdfPoint(if (grip.right) frame.left else frame.right, if (grip.top) frame.bottom else frame.top)
                val keep = constrain || shape is AnnotationShape.Stamp
                shape.resized(frame, corner(fixed, point, grip, frame, keep))
            }
            Grip.LineStart -> (shape as AnnotationShape.Line).let { it.copy(start = if (constrain) snapped(it.end, point) else point) }
            Grip.LineEnd -> (shape as AnnotationShape.Line).let { it.copy(end = if (constrain) snapped(it.start, point) else point) }
            Grip.CalloutTip -> (shape as AnnotationShape.TextBox).let { it.copy(callout = callout(point, it.rect)) }
        }
        return item.copy(shape = next)
    }

    private fun Float.between(a: Float, b: Float) = coerceIn(minOf(a, b), maxOf(a, b))

    private fun corner(fixed: PdfPoint, point: PdfPoint, grip: Grip.Corner, frame: PdfRect, keepRatio: Boolean): PdfRect {
        var width = (if (grip.right) point.x - fixed.x else fixed.x - point.x).coerceAtLeast(MIN_SIZE)
        var height = (if (grip.top) point.y - fixed.y else fixed.y - point.y).coerceAtLeast(MIN_SIZE)
        if (keepRatio && frame.width > 0f && frame.height > 0f) {
            val scale = maxOf(width / frame.width, height / frame.height)
            width = frame.width * scale
            height = frame.height * scale
        }
        val left = if (grip.right) fixed.x else fixed.x - width
        val bottom = if (grip.top) fixed.y else fixed.y - height
        return PdfRect(left, bottom, left + width, bottom + height)
    }

    private fun span(a: PdfPoint, b: PdfPoint, square: Boolean): PdfRect {
        if (!square) return PdfRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
        val side = maxOf(abs(b.x - a.x), abs(b.y - a.y))
        val left = if (b.x < a.x) a.x - side else a.x
        val bottom = if (b.y < a.y) a.y - side else a.y
        return PdfRect(left, bottom, left + side, bottom + side)
    }

    private fun snapped(from: PdfPoint, to: PdfPoint): PdfPoint {
        val step = PI / 4
        val angle = (atan2(to.y - from.y, to.x - from.x) / step).roundToInt() * step
        val length = distance(from, to)
        return PdfPoint(from.x + length * cos(angle).toFloat(), from.y + length * sin(angle).toFloat())
    }

    private fun PdfPoint.within(box: PdfRect) = PdfPoint(x.coerceIn(box.left, box.right), y.coerceIn(box.bottom, box.top))

    /** A rectangle [width] by [height] as displayed, whose displayed top left corner is [corner], kept on the page. */
    private fun upright(corner: PdfPoint, width: Float, height: Float, geometry: PageGeometry): PdfRect {
        val turn = geometry.rotation
        val across = if (turn.swapsAxes) height else width
        val up = if (turn.swapsAxes) width else height
        val left = if (turn == PageRotation.None || turn == PageRotation.Clockwise90) corner.x else corner.x - across
        val bottom = if (turn == PageRotation.Clockwise90 || turn == PageRotation.Half) corner.y else corner.y - up
        val box = geometry.box
        val x = left.coerceAtMost(box.right - across).coerceAtLeast(box.left)
        val y = bottom.coerceAtMost(box.top - up).coerceAtLeast(box.bottom)
        return PdfRect(x, y, x + across, y + up)
    }

    private fun centred(middle: PdfPoint, width: Float, height: Float, geometry: PageGeometry): PdfRect {
        val corner = when (geometry.rotation) {
            PageRotation.None -> PdfPoint(middle.x - width / 2, middle.y + height / 2)
            PageRotation.Clockwise90 -> PdfPoint(middle.x - height / 2, middle.y - width / 2)
            PageRotation.Half -> PdfPoint(middle.x + width / 2, middle.y - height / 2)
            PageRotation.Clockwise270 -> PdfPoint(middle.x + height / 2, middle.y + width / 2)
        }
        return upright(corner, width, height, geometry)
    }

    private fun defaultTextBox(at: PdfPoint, geometry: PageGeometry): PdfRect {
        val width = TEXT_WIDTH.coerceAtMost(geometry.displaySize.width / 2)
        return upright(at, width, state.value.settings.fontSize * 1.6f, geometry)
    }

    private fun calloutBox(tip: PdfPoint, end: PdfPoint, geometry: PageGeometry): PdfRect {
        val width = TEXT_WIDTH.coerceAtMost(geometry.displaySize.width / 2)
        val height = state.value.settings.fontSize * 2.4f
        // A tap leaves no direction, so the box goes up and to the right.
        val middle = if (distance(tip, end) >= MIN_SIZE) end else PdfPoint(tip.x + width, tip.y + height * 2)
        return centred(middle, width, height, geometry)
    }

    private fun notePlace(at: PdfPoint, geometry: PageGeometry): PdfPoint {
        val rect = centred(at, NOTE_SIZE, NOTE_SIZE, geometry)
        return when (geometry.rotation) {
            PageRotation.None -> PdfPoint(rect.left, rect.top)
            PageRotation.Clockwise90 -> PdfPoint(rect.left, rect.bottom)
            PageRotation.Half -> PdfPoint(rect.right, rect.bottom)
            PageRotation.Clockwise270 -> PdfPoint(rect.right, rect.top)
        }
    }

    private fun stamp(at: PdfPoint, geometry: PageGeometry): AnnotationShape {
        val settings = state.value.settings
        val choice = settings.stamp
        val subtitle = if (choice.signed) listOf(settings.author, dateText()).filter { it.isNotBlank() }.joinToString(", ") else ""
        val height = if (choice.signed) 48f else 36f
        val width = (Helvetica.width(choice.title, height * 0.5f, bold = true) + height * 0.8f)
            .coerceIn(height * 2, geometry.displaySize.width * 0.8f)
        return AnnotationShape.Stamp(centred(at, width, height, geometry), choice.title, subtitle, geometry.rotation)
    }

    /** Grows or shrinks the box to its text, keeping the edge where reading starts. */
    private fun fitted(shape: AnnotationShape.TextBox, text: String, style: AnnotationStyle): AnnotationShape.TextBox {
        val rect = shape.rect
        val height = textBoxHeight(text, shape.fontSize, if (shape.turn.swapsAxes) rect.height else rect.width, style)
        val next = when (shape.turn) {
            PageRotation.None -> rect.copy(bottom = rect.top - height)
            PageRotation.Clockwise90 -> rect.copy(right = rect.left + height)
            PageRotation.Half -> rect.copy(top = rect.bottom + height)
            PageRotation.Clockwise270 -> rect.copy(left = rect.right - height)
        }
        return shape.copy(rect = next, callout = callout(shape.callout.firstOrNull(), next))
    }

    private companion object {
        const val MIN_STEP = 0.6f
        const val MIN_SIZE = 4f
        const val MIN_TEXT_WIDTH = 24f
        const val TEXT_WIDTH = 180f
        const val GRIP_REACH = 1.5f
        const val SAME_DRAWING = 2_000L
    }
}
