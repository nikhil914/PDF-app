package io.github.nikhil914.pdfapp.domain

import kotlin.math.hypot

/** Whether a tap at [point] means this annotation. [reach] is in points. */
fun PdfAnnotation.isAt(point: PdfPoint, reach: Float): Boolean {
    val outer = bounds
    if (point.x !in outer.left - reach..outer.right + reach || point.y !in outer.bottom - reach..outer.top + reach) return false
    val slack = reach + style.width / 2
    return when (val shape = shape) {
        is AnnotationShape.Markup -> shape.quads.any { point in boundsOf(it.points, reach / 2) }
        is AnnotationShape.Ink -> shape.strokes.any { stroke -> strokeDistance(stroke, point) <= slack }
        is AnnotationShape.Line -> segmentDistance(point, shape.start, shape.end) <= slack
        is AnnotationShape.Box -> {
            // An empty box can be tapped only on its edge, so what is inside stays reachable.
            style.fill != null || point.x < outer.left + slack || point.x > outer.right - slack ||
                point.y < outer.bottom + slack || point.y > outer.top - slack
        }
        is AnnotationShape.TextBox ->
            point in shape.rect || shape.callout.zipWithNext().any { (a, b) -> segmentDistance(point, a, b) <= slack }
        is AnnotationShape.Note, is AnnotationShape.Stamp, is AnnotationShape.Other -> true
    }
}

val AnnotationShape.canMove: Boolean get() = this !is AnnotationShape.Markup && this !is AnnotationShape.Other

val AnnotationShape.canResize: Boolean get() = canMove && this !is AnnotationShape.Note

fun AnnotationShape.moved(dx: Float, dy: Float): AnnotationShape {
    fun PdfPoint.shift() = PdfPoint(x + dx, y + dy)
    fun PdfRect.shift() = PdfRect(left + dx, bottom + dy, right + dx, top + dy)
    return when (this) {
        is AnnotationShape.Ink -> copy(strokes = strokes.map { stroke -> stroke.map { it.copy(x = it.x + dx, y = it.y + dy) } })
        is AnnotationShape.Line -> copy(start = start.shift(), end = end.shift())
        is AnnotationShape.Box -> copy(rect = rect.shift())
        // The tip of a callout keeps pointing at the same spot.
        is AnnotationShape.TextBox -> rect.shift().let { copy(rect = it, callout = callout(callout.firstOrNull(), it)) }
        is AnnotationShape.Note -> copy(at = at.shift())
        is AnnotationShape.Stamp -> copy(rect = rect.shift())
        is AnnotationShape.Markup, is AnnotationShape.Other -> this
    }
}

/** Scales the shape so that what filled [from] fills [to]. */
fun AnnotationShape.resized(from: PdfRect, to: PdfRect): AnnotationShape {
    val sx = if (from.width > 0f) to.width / from.width else 1f
    val sy = if (from.height > 0f) to.height / from.height else 1f
    fun x(value: Float) = to.left + (value - from.left) * sx
    fun y(value: Float) = to.bottom + (value - from.bottom) * sy
    fun PdfPoint.scale() = PdfPoint(x(this.x), y(this.y))
    fun PdfRect.scale() = PdfRect(x(left), y(bottom), x(right), y(top))
    return when (this) {
        is AnnotationShape.Ink -> copy(strokes = strokes.map { stroke -> stroke.map { it.copy(x = x(it.x), y = y(it.y)) } })
        is AnnotationShape.Line -> copy(start = start.scale(), end = end.scale())
        is AnnotationShape.Box -> copy(rect = rect.scale())
        is AnnotationShape.TextBox -> rect.scale().let { copy(rect = it, callout = callout(callout.firstOrNull(), it)) }
        is AnnotationShape.Stamp -> copy(rect = rect.scale())
        is AnnotationShape.Note, is AnnotationShape.Markup, is AnnotationShape.Other -> this
    }
}

/** The rectangle resize handles sit on. */
val PdfAnnotation.frame: PdfRect
    get() = when (val shape = shape) {
        is AnnotationShape.TextBox -> shape.rect
        is AnnotationShape.Line -> boundsOf(listOf(shape.start, shape.end), 0f)
        is AnnotationShape.Ink -> boundsOf(shape.strokes.flatten().map { PdfPoint(it.x, it.y) }, 0f)
        else -> bounds
    }

/** A line from [tip] to the nearest side of [box], with a short level run into it. */
fun callout(tip: PdfPoint?, box: PdfRect): List<PdfPoint> {
    if (tip == null) return emptyList()
    if (tip in box) return emptyList()
    val middle = PdfPoint((box.left + box.right) / 2, (box.bottom + box.top) / 2)
    return when {
        tip.x < box.left -> listOf(tip, PdfPoint(box.left - minOf(KNEE, (box.left - tip.x) / 2), middle.y), PdfPoint(box.left, middle.y))
        tip.x > box.right -> listOf(tip, PdfPoint(box.right + minOf(KNEE, (tip.x - box.right) / 2), middle.y), PdfPoint(box.right, middle.y))
        tip.y < box.bottom -> listOf(tip, PdfPoint(middle.x, box.bottom))
        else -> listOf(tip, PdfPoint(middle.x, box.top))
    }
}

/** Removes every stroke that passes within [radius] of [at]. Null when nothing is left. */
fun AnnotationShape.Ink.eraseStrokes(at: PdfPoint, radius: Float, width: Float): AnnotationShape.Ink? {
    val kept = strokes.filter { strokeDistance(it, at) > radius + width / 2 }
    return if (kept.size == strokes.size) this else kept.takeIf { it.isNotEmpty() }?.let { copy(strokes = it) }
}

/** Cuts the part of each stroke inside the circle, as a rubber does. Null when nothing is left. */
fun AnnotationShape.Ink.eraseInside(at: PdfPoint, radius: Float): AnnotationShape.Ink? {
    if (strokes.none { strokeDistance(it, at) < radius }) return this
    val kept = strokes.flatMap { cut(it, at, radius) }
    return kept.takeIf { it.isNotEmpty() }?.let { copy(strokes = it) }
}

private fun cut(stroke: List<InkPoint>, at: PdfPoint, radius: Float): List<List<InkPoint>> {
    fun outside(point: InkPoint) = hypot(point.x - at.x, point.y - at.y) >= radius
    if (stroke.size == 1) return if (outside(stroke[0])) listOf(stroke) else emptyList()
    val pieces = ArrayList<List<InkPoint>>()
    var piece = ArrayList<InkPoint>()
    fun finish() {
        if (piece.size > 1) pieces += piece
        piece = ArrayList()
    }
    if (outside(stroke[0])) piece += stroke[0]
    for ((from, to) in stroke.zipWithNext()) {
        for (t in crossings(from, to, at, radius)) {
            val edge = InkPoint(
                from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t,
                from.pressure + (to.pressure - from.pressure) * t,
            )
            if (piece.isNotEmpty()) {
                piece += edge
                finish()
            } else {
                piece += edge
            }
        }
        if (outside(to)) piece += to else finish()
    }
    finish()
    return pieces
}

/** Where the segment meets the circle, as fractions of its length in order. */
private fun crossings(from: InkPoint, to: InkPoint, at: PdfPoint, radius: Float): List<Float> {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val fx = from.x - at.x
    val fy = from.y - at.y
    val a = dx * dx + dy * dy
    if (a == 0f) return emptyList()
    val b = 2 * (fx * dx + fy * dy)
    val c = fx * fx + fy * fy - radius * radius
    val root = b * b - 4 * a * c
    if (root <= 0f) return emptyList()
    val half = kotlin.math.sqrt(root)
    return listOf((-b - half) / (2 * a), (-b + half) / (2 * a)).filter { it > 0f && it < 1f }
}

private fun strokeDistance(stroke: List<InkPoint>, point: PdfPoint): Float = when (stroke.size) {
    0 -> Float.MAX_VALUE
    1 -> hypot(stroke[0].x - point.x, stroke[0].y - point.y)
    else -> stroke.zipWithNext { a, b -> segmentDistance(point, PdfPoint(a.x, a.y), PdfPoint(b.x, b.y)) }.min()
}

internal fun segmentDistance(point: PdfPoint, from: PdfPoint, to: PdfPoint): Float {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val length = dx * dx + dy * dy
    val t = if (length == 0f) 0f else (((point.x - from.x) * dx + (point.y - from.y) * dy) / length).coerceIn(0f, 1f)
    return hypot(point.x - (from.x + dx * t), point.y - (from.y + dy * t))
}

private const val KNEE = 18f

/** The words under a text markup, one line per marked run. */
fun PageText.under(quads: List<PdfQuad>): String = quads.joinToString("\n") { quad ->
    val area = boundsOf(quad.points, 0f)
    val inside = text.indices.filter { index ->
        val box = box(index) ?: return@filter false
        PdfPoint((box.left + box.right) / 2, (box.bottom + box.top) / 2) in area
    }
    if (inside.isEmpty()) "" else text.substring(inside.first(), inside.last() + 1).replace(Regex("[\\r\\n]+"), " ")
}.trim()
