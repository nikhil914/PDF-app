package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.abs

/**
 * Looks for a bright sheet on a darker table and returns its corners, or the whole picture when it is
 * not sure. A first guess that is easy to correct by hand, so it needs no more than a small picture.
 */
internal fun RasterImage.findSheet(): Quad {
    if (width < 16 || height < 16) return Quad.Whole
    val bright = BooleanArray(width * height).also { mask ->
        val light = IntArray(mask.size) { luma(it * 4) }
        val limit = split(light)
        for (index in mask.indices) mask[index] = light[index] > limit
    }
    val sheet = largestPart(bright)
    if (sheet.size < bright.size * SMALLEST_SHARE) return Quad.Whole
    val outline = outline(sheet)
    if (outline.size < 4) return Quad.Whole
    val corners = fourCorners(outline)
    val first = corners.indices.minBy { corners[it].x / width + corners[it].y / height }
    val quad = Quad.of(List(4) { corners[(first + it) % 4] }.map { Corner(it.x / width, it.y / height) })
    val cornersArea = area(corners)
    return when {
        !quad.isUsable || cornersArea <= 0f -> Quad.Whole
        // A sheet has straight sides. A lamp, a window or half a room has not.
        cornersArea / area(outline) < STRAIGHT -> Quad.Whole
        quad.isNear(Quad.Whole, EDGE) -> Quad.Whole
        else -> quad
    }
}

private class Spot(val x: Float, val y: Float)

/** The brightness that best tells two groups of pixels apart (Otsu's method). */
private fun split(light: IntArray): Int {
    val counts = IntArray(256)
    for (value in light) counts[value]++
    val total = light.sumOf { it.toLong() }.toDouble()
    var below = 0
    var belowSum = 0.0
    var best = 127
    var bestSpread = -1.0
    for (value in 0..254) {
        below += counts[value]
        belowSum += value.toDouble() * counts[value]
        val above = light.size - below
        if (below == 0 || above == 0) continue
        val difference = belowSum / below - (total - belowSum) / above
        val spread = below.toDouble() * above * difference * difference
        if (spread > bestSpread) {
            bestSpread = spread
            best = value
        }
    }
    return best
}

/** The positions of the largest group of touching bright pixels. */
private fun RasterImage.largestPart(bright: BooleanArray): IntArray {
    val waiting = IntArray(bright.size)
    var best = IntArray(0)
    for (start in bright.indices) {
        if (!bright[start]) continue
        var end = 0
        waiting[end++] = start
        bright[start] = false
        var next = 0
        while (next < end) {
            val at = waiting[next++]
            val x = at % width
            if (x > 0 && bright[at - 1]) { bright[at - 1] = false; waiting[end++] = at - 1 }
            if (x < width - 1 && bright[at + 1]) { bright[at + 1] = false; waiting[end++] = at + 1 }
            if (at >= width && bright[at - width]) { bright[at - width] = false; waiting[end++] = at - width }
            if (at < bright.size - width && bright[at + width]) { bright[at + width] = false; waiting[end++] = at + width }
        }
        if (end > best.size) best = waiting.copyOf(end)
    }
    return best
}

/** The line a rubber band around the pixels would take, clockwise. Pixels count with all four of their own corners. */
private fun RasterImage.outline(pixels: IntArray): List<Spot> {
    val left = IntArray(height) { Int.MAX_VALUE }
    val right = IntArray(height) { -1 }
    for (at in pixels) {
        val x = at % width
        val y = at / width
        if (x < left[y]) left[y] = x
        if (x + 1 > right[y]) right[y] = x + 1
    }
    fun half(rows: IntProgression, side: IntArray, below: Int): List<Spot> {
        val band = ArrayList<Spot>()
        for (y in rows) {
            if (right[y] < 0) continue
            for (edge in if (below == 1) listOf(0, 1) else listOf(1, 0)) {
                val spot = Spot(side[y].toFloat(), (y + edge).toFloat())
                while (band.size >= 2 && turn(band[band.size - 2], band.last(), spot) <= 0f) band.removeAt(band.lastIndex)
                band += spot
            }
        }
        return band
    }
    // Down the right side and up the left one.
    return half(0 until height, right, 1) + half(height - 1 downTo 0, left, -1)
}

/** The four points of the outline that have the most between them, clockwise. */
private fun fourCorners(outline: List<Spot>): List<Spot> {
    var best = outline.take(4)
    var most = 0f
    for (one in 0 until outline.size - 2) for (other in one + 2 until outline.size) {
        fun farthest(range: IntRange) = range.maxBy { turn(outline[one], outline[other], outline[it % outline.size]).let(::abs) } % outline.size
        val between = farthest(one + 1 until other)
        val beyond = if (other + 1 < outline.size + one) farthest(other + 1 until outline.size + one) else continue
        val corners = listOf(outline[one], outline[between], outline[other], outline[beyond])
        val area = area(corners)
        if (area > most) {
            most = area
            best = corners
        }
    }
    return best
}

private fun turn(a: Spot, b: Spot, c: Spot) = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)

private fun area(spots: List<Spot>): Float {
    var doubled = 0f
    for (index in spots.indices) {
        val next = spots[(index + 1) % spots.size]
        doubled += spots[index].x * next.y - next.x * spots[index].y
    }
    return abs(doubled) / 2
}

private const val SMALLEST_SHARE = 0.12f
private const val STRAIGHT = 0.93f
private const val EDGE = 0.02f
