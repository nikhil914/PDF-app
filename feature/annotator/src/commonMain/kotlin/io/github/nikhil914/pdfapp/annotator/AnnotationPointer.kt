package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.editing.tools.PagePosition
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.reader.ReaderAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Hands the pointer to the tools before the page underneath sees it. What the tools do not want is
 * left untouched, so scrolling, pinching and selecting text go on working.
 */
@Composable
fun Modifier.annotationInput(annotator: Annotator): Modifier {
    val scope = rememberCoroutineScope()
    val state by annotator.tools.state.collectAsState()
    return annotationInput(annotator, scope, state.tool)
}

private fun Modifier.annotationInput(annotator: Annotator, scope: CoroutineScope, tool: Tool?): Modifier = this
    .then(if (tool == null) Modifier else Modifier.pointerHoverIcon(if (tool.marksText) PointerIcon.Text else PointerIcon.Crosshair, true))
    .onPreviewKeyEvent { annotator.key(it) }
    .pointerInput(annotator) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            with(Gesture(this, annotator, scope, down)) { run() }
        }
    }

private class Gesture(
    density: Density,
    private val annotator: Annotator,
    private val scope: CoroutineScope,
    private val down: PointerInputChange,
) {
    private val tools = annotator.tools
    private val stylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
    private val scale = annotator.reader.viewport.scale
    private val reach = with(density) { (if (down.type == PointerType.Mouse) 5.dp else 12.dp).toPx() } / scale

    suspend fun AwaitPointerEventScope.run() {
        val tool = tools.state.value.tool
        val settings = tools.state.value.settings
        val freehand = tool == Tool.Pen || tool == Tool.Brush || tool == Tool.Eraser
        if (stylus && freehand && !settings.penOnly) tools.change(settings.copy(penOnly = true))
        // Once a stylus is in use, a finger or palm on the page only scrolls.
        if (freehand && down.type == PointerType.Touch && settings.penOnly) return
        if (tool != null && tool.marksText && down.type != PointerType.Eraser) return markText(MarkupKind.valueOf(tool.name))

        val start = locate(down.position, down.pressure()) ?: return
        if (!tools.press(start, reach, eraser = down.type == PointerType.Eraser)) {
            if (tool == null) watchForTap(start)
            return
        }
        down.consume()
        var moved = false
        val finished = track { change ->
            moved = moved || (change.position - down.position).getDistance() > viewConfiguration.touchSlop / 2
            // The points between two frames keep fast strokes round.
            for (earlier in change.historical) locate(earlier.position, change.pressure(), start.page)?.let { tools.drag(it) }
            val constrain = currentEvent.keyboardModifiers.isShiftPressed
            if (tool != null || moved) locate(change.position, change.pressure(), start.page)?.let { tools.drag(it, constrain) }
        }
        if (finished) tools.release() else tools.cancel()
        if (finished && tool == null && !moved) tools.tap(start, reach)
    }

    /** Follows the first pointer to its release. False when a second finger took over. */
    private suspend fun AwaitPointerEventScope.track(onMove: (PointerInputChange) -> Unit): Boolean {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: return false
            if (stylus) {
                // The hand resting beside the pen must not zoom the page.
                event.changes.forEach { if (it.id != down.id) it.consume() }
            } else if (event.changes.count { it.pressed } > 1) {
                return false
            }
            onMove(change)
            change.consume()
            if (!change.pressed) return true
        }
    }

    private suspend fun AwaitPointerEventScope.watchForTap(start: PagePosition) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: return
            if (event.changes.size > 1) return
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return
            if (change.pressed) continue
            if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) tools.tap(start, reach)
            return
        }
    }

    private suspend fun AwaitPointerEventScope.markText(kind: MarkupKind) {
        val anchor = textAt(down.position, TEXT_REACH) ?: return
        val store = annotator.reader.store
        down.consume()
        val finished = track { change ->
            textAt(change.position, Float.MAX_VALUE)?.let { store.dispatch(ReaderAction.Select(TextSelection(anchor, it))) }
        }
        if (finished) scope.launch { annotator.markSelection(kind) } else store.dispatch(ReaderAction.Select(null))
    }

    private fun textAt(position: Offset, reach: Float): TextPosition? {
        val at = locate(position, 1f) ?: return null
        val text = annotator.reader.store.state.value.content[at.page]?.text ?: return null
        return text.indexAt(at.point, reach).takeIf { it >= 0 }?.let { TextPosition(at.page, it) }
    }

    /** Mice and most fingers report no real pressure. */
    private fun PointerInputChange.pressure() = if (stylus) pressure.coerceIn(0.05f, 1f) else 1f

    /** A screen position on [page], or on the nearest page when none is given. */
    private fun locate(position: Offset, pressure: Float, page: Int? = null): PagePosition? {
        val viewport = annotator.reader.viewport
        val point = position + viewport.offset
        val placement = if (page != null) {
            viewport.layout.placement(page)
        } else {
            viewport.layout.visible(viewport.visibleRect).minByOrNull {
                val dx = maxOf(it.rect.left - point.x, 0f, point.x - it.rect.right)
                val dy = maxOf(it.rect.top - point.y, 0f, point.y - it.rect.bottom)
                dx * dx + dy * dy
            }
        } ?: return null
        val geometry = annotator.reader.store.state.value.content[placement.page]?.geometry ?: return null
        val mapper = CoordinateMapper(geometry, placement.rect.width / geometry.displaySize.width)
        val inPage = ViewPoint(point.x - placement.rect.left, point.y - placement.rect.top)
        return PagePosition(placement.page, mapper.toPdf(inPage), geometry, pressure)
    }

    private companion object {
        const val TEXT_REACH = 24f
    }
}

private fun Annotator.key(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val command = event.isCtrlPressed || event.isMetaPressed
    val state = tools.state.value
    when {
        command && event.key == Key.Z -> if (event.isShiftPressed) redo() else undo()
        command && event.key == Key.Y -> redo()
        command -> return false
        event.key == Key.Delete || event.key == Key.Backspace -> tools.delete(state.selected ?: return false)
        event.key == Key.Enter && state.selected != null -> tools.openComment(state.selected)
        event.key == Key.Escape && (state.tool != null || state.selected != null) -> tools.choose(null)
        else -> return false
    }
    return true
}
