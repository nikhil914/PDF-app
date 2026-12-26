package io.github.nikhil914.pdfapp.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

sealed interface PathStep {
    data class Move(val to: PdfPoint) : PathStep

    data class Line(val to: PdfPoint) : PathStep

    data class Curve(val control1: PdfPoint, val control2: PdfPoint, val to: PdfPoint) : PathStep

    data object Close : PathStep
}

sealed interface Mark {
    /** Lines have round ends and joins. Fills use the nonzero rule. */
    data class Path(val steps: List<PathStep>, val stroke: PdfColor?, val width: Float, val fill: PdfColor?) : Mark

    /** One line of text whose baseline starts at [at]. */
    data class Text(
        val text: String,
        val at: PdfPoint,
        val size: Float,
        val color: PdfColor,
        val bold: Boolean,
        val turn: PageRotation,
    ) : Mark
}

/** What an annotation looks like, for the screen and for the file alike. */
class AnnotationDrawing(
    val marks: List<Mark>,
    val opacity: Float,
    /** Tints what is under it, as ink does on paper. */
    val multiply: Boolean,
    val bounds: PdfRect,
)

/** Null for a shape only the file can describe. */
fun PdfAnnotation.drawing(): AnnotationDrawing? {
    val marks = when (val shape = shape) {
        is AnnotationShape.Markup -> markup(shape, style)
        is AnnotationShape.Ink -> ink(shape, style)
        is AnnotationShape.Line -> line(shape, style)
        is AnnotationShape.Box -> box(shape, style)
        is AnnotationShape.TextBox -> textBox(shape, style, contents)
        is AnnotationShape.Note -> note(shape, style)
        is AnnotationShape.Stamp -> stamp(shape, style)
        is AnnotationShape.Other -> return null
    }
    val multiply = (shape as? AnnotationShape.Markup)?.kind == MarkupKind.Highlight ||
        (shape as? AnnotationShape.Ink)?.highlighter == true
    return AnnotationDrawing(marks, style.opacity, multiply, bounds)
}

/** The space the annotation takes on the page, line width included. */
val PdfAnnotation.bounds: PdfRect
    get() = when (val shape = shape) {
        is AnnotationShape.Markup -> boundsOf(shape.quads.flatMap { it.points }, 1f)
        is AnnotationShape.Ink -> boundsOf(shape.strokes.flatten().map { PdfPoint(it.x, it.y) }, style.width / 2 + 1f)
        is AnnotationShape.Line -> boundsOf(
            listOf(shape.start, shape.end),
            if (shape.startArrow || shape.endArrow) arrowSize(style.width) + style.width else style.width / 2 + 1f,
        )
        is AnnotationShape.Box -> shape.rect
        is AnnotationShape.TextBox ->
            if (shape.callout.isEmpty()) shape.rect
            else boundsOf(shape.callout, arrowSize(style.width) + style.width).union(shape.rect)
        is AnnotationShape.Note -> noteRect(shape)
        is AnnotationShape.Stamp -> shape.rect
        is AnnotationShape.Other -> shape.rect
    }

internal fun boundsOf(points: List<PdfPoint>, pad: Float): PdfRect {
    if (points.isEmpty()) return PdfRect(0f, 0f, 0f, 0f)
    return PdfRect(points.minOf { it.x } - pad, points.minOf { it.y } - pad, points.maxOf { it.x } + pad, points.maxOf { it.y } + pad)
}

/** A rectangle measured the way the reader sees it: x to the right, y up, from its lower left corner. */
private class UprightFrame(private val rect: PdfRect, private val turn: PageRotation) {
    val width = if (turn.swapsAxes) rect.height else rect.width
    val height = if (turn.swapsAxes) rect.width else rect.height

    fun at(x: Float, y: Float): PdfPoint = when (turn) {
        PageRotation.None -> PdfPoint(rect.left + x, rect.bottom + y)
        PageRotation.Clockwise90 -> PdfPoint(rect.right - y, rect.bottom + x)
        PageRotation.Half -> PdfPoint(rect.right - x, rect.top - y)
        PageRotation.Clockwise270 -> PdfPoint(rect.left + y, rect.top - x)
    }

    fun rectangle(inset: Float): List<PathStep> = polygon(
        listOf(at(inset, inset), at(width - inset, inset), at(width - inset, height - inset), at(inset, height - inset)),
    )
}

private fun polygon(points: List<PdfPoint>): List<PathStep> =
    listOf(PathStep.Move(points.first())) + points.drop(1).map(PathStep::Line) + PathStep.Close

private fun mix(a: PdfPoint, b: PdfPoint, t: Float) = PdfPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun distance(a: PdfPoint, b: PdfPoint) = hypot(a.x - b.x, a.y - b.y)

private fun markup(shape: AnnotationShape.Markup, style: AnnotationStyle): List<Mark> = when (shape.kind) {
    MarkupKind.Highlight -> listOf(
        Mark.Path(
            shape.quads.flatMap { polygon(listOf(it.topLeft, it.topRight, it.bottomRight, it.bottomLeft)) },
            stroke = null,
            width = 0f,
            fill = style.color,
        ),
    )
    // Each line follows the height of its own text.
    else -> shape.quads.map { quad ->
        val height = distance(quad.topLeft, quad.bottomLeft)
        val at = if (shape.kind == MarkupKind.StrikeOut) 0.45f else 0.06f
        val from = mix(quad.bottomLeft, quad.topLeft, at)
        val to = mix(quad.bottomRight, quad.topRight, at)
        val steps = if (shape.kind == MarkupKind.Squiggly) wave(from, to, height) else listOf(PathStep.Move(from), PathStep.Line(to))
        Mark.Path(steps, style.color, (height / 14f).coerceAtLeast(0.5f), null)
    }
}

private fun wave(from: PdfPoint, to: PdfPoint, height: Float): List<PathStep> {
    val length = distance(from, to)
    if (length == 0f || height == 0f) return listOf(PathStep.Move(from), PathStep.Line(to))
    val count = ceil(length / (height / 5f)).toInt().coerceIn(2, 2_000)
    val nx = -(to.y - from.y) / length * height * 0.1f
    val ny = (to.x - from.x) / length * height * 0.1f
    return List(count + 1) { index ->
        val base = mix(from, to, index / count.toFloat())
        val point = if (index % 2 == 1) PdfPoint(base.x + nx, base.y + ny) else base
        if (index == 0) PathStep.Move(point) else PathStep.Line(point)
    }
}

private fun ink(shape: AnnotationShape.Ink, style: AnnotationStyle): List<Mark> {
    val strokes = shape.strokes.filter { it.isNotEmpty() }
    val pressed = strokes.any { stroke -> stroke.any { abs(it.pressure - stroke[0].pressure) > 0.01f || it.pressure < 0.99f } }
    // One path for all strokes, so a see-through colour does not darken where they cross.
    return if (pressed && !shape.highlighter) {
        listOf(Mark.Path(strokes.flatMap { inkOutline(it, style.width) }, null, 0f, style.color))
    } else {
        listOf(Mark.Path(strokes.flatMap(::smooth), style.color, style.width, null))
    }
}

/** A curve through every point of the stroke. */
fun smooth(stroke: List<InkPoint>): List<PathStep> {
    val points = stroke.map { PdfPoint(it.x, it.y) }
    val steps = ArrayList<PathStep>(points.size)
    steps += PathStep.Move(points[0])
    if (points.size < 3) {
        steps += PathStep.Line(points.last())
        return steps
    }
    for (index in 0 until points.lastIndex) {
        val before = points[(index - 1).coerceAtLeast(0)]
        val from = points[index]
        val to = points[index + 1]
        val after = points[(index + 2).coerceAtMost(points.lastIndex)]
        steps += PathStep.Curve(
            PdfPoint(from.x + (to.x - before.x) / 6, from.y + (to.y - before.y) / 6),
            PdfPoint(to.x - (after.x - from.x) / 6, to.y - (after.y - from.y) / 6),
            to,
        )
    }
    return steps
}

/** The edge of a stroke whose width follows the pressure, with round ends. */
private fun inkOutline(stroke: List<InkPoint>, width: Float): List<PathStep> {
    fun radius(point: InkPoint) = width / 2 * (MIN_PRESSURE_WIDTH + (1 - MIN_PRESSURE_WIDTH) * point.pressure.coerceIn(0f, 1f))
    val first = stroke.first()
    val last = stroke.last()
    // The edge runs clockwise and the ends must too: opposite windings would cut a hole.
    val ends = circle(first.x, first.y, radius(first)) + circle(last.x, last.y, radius(last))
    if (stroke.size < 2) return ends
    val left = ArrayList<PdfPoint>(stroke.size)
    val right = ArrayList<PdfPoint>(stroke.size)
    for ((index, point) in stroke.withIndex()) {
        val before = stroke[(index - 1).coerceAtLeast(0)]
        val after = stroke[(index + 1).coerceAtMost(stroke.lastIndex)]
        val dx = after.x - before.x
        val dy = after.y - before.y
        val length = hypot(dx, dy)
        if (length == 0f) continue
        val r = radius(point)
        left += PdfPoint(point.x - dy / length * r, point.y + dx / length * r)
        right += PdfPoint(point.x + dy / length * r, point.y - dx / length * r)
    }
    return if (left.isEmpty()) ends else polygon(left + right.asReversed()) + ends
}

/** Clockwise. */
private fun circle(x: Float, y: Float, radius: Float): List<PathStep> = ellipse(x, y, radius, radius)

private fun ellipse(x: Float, y: Float, rx: Float, ry: Float): List<PathStep> {
    val kx = rx * ARC
    val ky = ry * ARC
    return listOf(
        PathStep.Move(PdfPoint(x + rx, y)),
        PathStep.Curve(PdfPoint(x + rx, y - ky), PdfPoint(x + kx, y - ry), PdfPoint(x, y - ry)),
        PathStep.Curve(PdfPoint(x - kx, y - ry), PdfPoint(x - rx, y - ky), PdfPoint(x - rx, y)),
        PathStep.Curve(PdfPoint(x - rx, y + ky), PdfPoint(x - kx, y + ry), PdfPoint(x, y + ry)),
        PathStep.Curve(PdfPoint(x + kx, y + ry), PdfPoint(x + rx, y + ky), PdfPoint(x + rx, y)),
        PathStep.Close,
    )
}

private fun arrowSize(width: Float) = 6f + width * 3f

private fun arrow(tip: PdfPoint, from: PdfPoint, width: Float): List<PathStep> {
    val angle = atan2(from.y - tip.y, from.x - tip.x)
    val size = arrowSize(width)
    fun side(turn: Double) = PdfPoint(tip.x + size * cos(angle + turn).toFloat(), tip.y + size * sin(angle + turn).toFloat())
    return listOf(PathStep.Move(side(PI / 7)), PathStep.Line(tip), PathStep.Line(side(-PI / 7)))
}

private fun line(shape: AnnotationShape.Line, style: AnnotationStyle): List<Mark> {
    val steps = ArrayList<PathStep>()
    steps += PathStep.Move(shape.start)
    steps += PathStep.Line(shape.end)
    if (shape.startArrow) steps += arrow(shape.start, shape.end, style.width)
    if (shape.endArrow) steps += arrow(shape.end, shape.start, style.width)
    return listOf(Mark.Path(steps, style.color, style.width, null))
}

private fun box(shape: AnnotationShape.Box, style: AnnotationStyle): List<Mark> {
    val rect = shape.rect
    val inset = minOf(style.width / 2, rect.width / 2, rect.height / 2)
    val steps = when (shape.kind) {
        BoxKind.Rectangle -> UprightFrame(rect, PageRotation.None).rectangle(inset)
        BoxKind.Ellipse -> ellipse(
            (rect.left + rect.right) / 2, (rect.bottom + rect.top) / 2, rect.width / 2 - inset, rect.height / 2 - inset,
        )
        BoxKind.Cloud -> cloud(rect, inset)
    }
    return listOf(Mark.Path(steps, style.color, style.width, style.fill))
}

private fun cloud(rect: PdfRect, inset: Float): List<PathStep> {
    val target = minOf(CLOUD_BUMP, rect.width / 3, rect.height / 3).coerceAtLeast(1f)
    // A bump rises half its own length above the edge it sits on.
    val edge = inset + target / 2
    val left = rect.left + edge
    val right = rect.right - edge
    val bottom = rect.bottom + edge
    val top = rect.top - edge
    val corners = listOf(PdfPoint(left, bottom), PdfPoint(left, top), PdfPoint(right, top), PdfPoint(right, bottom))
    val steps = ArrayList<PathStep>()
    steps += PathStep.Move(corners[0])
    for (index in corners.indices) {
        val from = corners[index]
        val to = corners[(index + 1) % 4]
        val length = distance(from, to)
        if (length <= 0f) continue
        val count = (length / target).toInt().coerceAtLeast(1)
        // Clockwise, so outside is to the left.
        val rise = length / count * minOf(1f, target / (length / count)) * 2 / 3
        val nx = -(to.y - from.y) / length * rise
        val ny = (to.x - from.x) / length * rise
        for (bump in 0 until count) {
            val a = mix(from, to, bump / count.toFloat())
            val b = mix(from, to, (bump + 1) / count.toFloat())
            steps += PathStep.Curve(PdfPoint(a.x + nx, a.y + ny), PdfPoint(b.x + nx, b.y + ny), b)
        }
    }
    steps += PathStep.Close
    return steps
}

private fun textBox(shape: AnnotationShape.TextBox, style: AnnotationStyle, contents: String): List<Mark> {
    val marks = ArrayList<Mark>()
    if (shape.callout.size >= 2) {
        val steps = shape.callout.mapIndexed { index, point -> if (index == 0) PathStep.Move(point) else PathStep.Line(point) }
        val width = style.width.coerceAtLeast(0.5f)
        marks += Mark.Path(steps + arrow(shape.callout[0], shape.callout[1], width), style.color, width, null)
    }
    val frame = UprightFrame(shape.rect, shape.turn)
    if (style.width > 0f || style.fill != null) {
        marks += Mark.Path(frame.rectangle(style.width / 2), style.color.takeIf { style.width > 0f }, style.width, style.fill)
    }
    val pad = textPadding(style)
    var baseline = frame.height - pad - shape.fontSize * ASCENT
    for (text in wrapText(contents, shape.fontSize, frame.width - pad * 2)) {
        if (baseline < 0f) break
        if (text.isNotBlank()) marks += Mark.Text(text, frame.at(pad, baseline), shape.fontSize, shape.textColor, false, shape.turn)
        baseline -= shape.fontSize * LEADING
    }
    return marks
}

private fun textPadding(style: AnnotationStyle) = style.width + 3f

/** The height a text box [width] wide needs to show all of [contents]. */
fun textBoxHeight(contents: String, fontSize: Float, width: Float, style: AnnotationStyle): Float {
    val pad = textPadding(style)
    val lines = wrapText(contents, fontSize, width - pad * 2).size.coerceAtLeast(1)
    return pad * 2 + fontSize * (LEADING * (lines - 1) + ASCENT + DESCENT)
}

fun wrapText(text: String, size: Float, width: Float): List<String> {
    val lines = ArrayList<String>()
    for (paragraph in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
        var line = ""
        for (word in paragraph.split(' ')) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (Helvetica.width(longer, size) <= width) {
                line = longer
                continue
            }
            if (line.isNotEmpty()) lines += line
            line = word
            while (line.length > 1 && Helvetica.width(line, size) > width) {
                var cut = line.length - 1
                while (cut > 1 && Helvetica.width(line.substring(0, cut), size) > width) cut--
                if (line[cut - 1].isHighSurrogate()) cut = if (cut > 1) cut - 1 else 2
                if (cut >= line.length) break
                lines += line.substring(0, cut)
                line = line.substring(cut)
            }
        }
        lines += line
    }
    return lines
}

const val NOTE_SIZE = 20f

private fun noteRect(shape: AnnotationShape.Note): PdfRect {
    val x = shape.at.x
    val y = shape.at.y
    // The icon hangs right and down from its corner, as the reader sees it.
    return when (shape.turn) {
        PageRotation.None -> PdfRect(x, y - NOTE_SIZE, x + NOTE_SIZE, y)
        PageRotation.Clockwise90 -> PdfRect(x, y, x + NOTE_SIZE, y + NOTE_SIZE)
        PageRotation.Half -> PdfRect(x - NOTE_SIZE, y, x, y + NOTE_SIZE)
        PageRotation.Clockwise270 -> PdfRect(x - NOTE_SIZE, y - NOTE_SIZE, x, y)
    }
}

private fun note(shape: AnnotationShape.Note, style: AnnotationStyle): List<Mark> {
    val frame = UprightFrame(noteRect(shape), shape.turn)
    fun points(vararg xy: Float) = xy.toList().chunked(2).map { (x, y) -> frame.at(x, y) }
    val bubble = polygon(points(2f, 18f, 18f, 18f, 18f, 7f, 9.5f, 7f, 5f, 3f, 6f, 7f, 2f, 7f))
    val lines = points(5f, 14.5f, 15f, 14.5f, 5f, 11f, 12.5f, 11f).chunked(2).flatMap { (a, b) -> listOf(PathStep.Move(a), PathStep.Line(b)) }
    return listOf(Mark.Path(bubble, NOTE_INK, 1f, style.color), Mark.Path(lines, NOTE_INK, 0.8f, null))
}

private fun stamp(shape: AnnotationShape.Stamp, style: AnnotationStyle): List<Mark> {
    val frame = UprightFrame(shape.rect, shape.turn)
    val border = (frame.height / 18f).coerceIn(0.75f, 3f)
    val marks = arrayListOf<Mark>(Mark.Path(frame.rectangle(border / 2), style.color, border, style.fill))
    val pad = border * 2.5f
    val room = (frame.width - pad * 2).coerceAtLeast(1f)
    fun fit(text: String, height: Float, bold: Boolean) =
        minOf(height, room / Helvetica.width(text, 1f, bold).coerceAtLeast(0.01f)).coerceAtLeast(1f)

    fun centred(text: String, size: Float, middle: Float, bold: Boolean) {
        val x = (frame.width - Helvetica.width(text, size, bold)) / 2
        marks += Mark.Text(text, frame.at(x, middle - size * CAP_HEIGHT / 2), size, style.color, bold, shape.turn)
    }
    if (shape.subtitle.isBlank()) {
        centred(shape.title, fit(shape.title, frame.height * 0.62f, true), frame.height / 2, true)
    } else {
        centred(shape.title, fit(shape.title, frame.height * 0.46f, true), frame.height * 0.64f, true)
        centred(shape.subtitle, fit(shape.subtitle, frame.height * 0.22f, false), frame.height * 0.25f, false)
    }
    return marks
}

/** Advance widths of the standard Helvetica faces, which every PDF viewer has. */
object Helvetica {
    fun width(text: String, size: Float, bold: Boolean = false): Float {
        var units = 0
        for (char in text) {
            units += when (char) {
                in ' '..'~' -> (if (bold) BOLD else REGULAR)[char - ' ']
                in '\u0300'..'\u036F', '\u200B', '\u200C', '\u200D' -> 0
                in '\u1100'..'\u11FF', in '\u2E80'..'\uD7FF', in '\uF900'..'\uFAFF', in '\uFF00'..'\uFF60' -> 1000
                else -> if (char.isSurrogate()) 500 else 600
            }
        }
        return units * size / 1000f
    }

    private val REGULAR = intArrayOf(
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
        1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
        333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
        556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
    )
    private val BOLD = intArrayOf(
        278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
        975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
        333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
        611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584,
    )
}

private val NOTE_INK = PdfColor(0x3A2E10)
private const val ARC = 0.5522848f
private const val ASCENT = 0.8f
private const val DESCENT = 0.25f
private const val LEADING = 1.2f
private const val CAP_HEIGHT = 0.72f
private const val CLOUD_BUMP = 14f
private const val MIN_PRESSURE_WIDTH = 0.2f
