package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Cuts [sheet] out of the photo as if it had been taken from straight above, turned clockwise by [quarterTurns]. */
internal fun RasterImage.straighten(sheet: Quad, quarterTurns: Int = 0): RasterImage {
    if (sheet == Quad.Whole && quarterTurns.mod(4) == 0) return this
    val points = sheet.turned(quarterTurns).corners.map { it.x * width to it.y * height }
    fun distance(from: Int, to: Int) = hypot(points[from].first - points[to].first, points[from].second - points[to].second)
    var wide = max(distance(0, 1), distance(3, 2))
    var tall = max(distance(0, 3), distance(1, 2))
    // The far side of a sheet looks shorter, so what is almost a usual paper size is taken to be one.
    if (sheet != Quad.Whole) {
        val paper = PAPER.minBy { abs(it - max(wide, tall) / minOf(wide, tall)) }
        if (abs(max(wide, tall) / minOf(wide, tall) / paper - 1) < PAPER_TOLERANCE) {
            if (tall >= wide) wide = tall / paper else tall = wide / paper
        }
    }
    return warp(points, wide.roundToInt().coerceAtLeast(1), tall.roundToInt().coerceAtLeast(1))
}

/** Maps the unit square onto the four [points], which is the same as looking at a flat sheet from an angle. */
private fun RasterImage.warp(points: List<Pair<Float, Float>>, newWidth: Int, newHeight: Int): RasterImage {
    val (x0, y0) = points[0]
    val (x1, y1) = points[1]
    val (x2, y2) = points[2]
    val (x3, y3) = points[3]
    val sumX = x0 - x1 + x2 - x3
    val sumY = y0 - y1 + y2 - y3
    val scale = (x1 - x2) * (y3 - y2) - (x3 - x2) * (y1 - y2)
    val g = (sumX * (y3 - y2) - (x3 - x2) * sumY) / scale
    val h = ((x1 - x2) * sumY - sumX * (y1 - y2)) / scale
    val a = x1 - x0 + g * x1
    val b = x3 - x0 + h * x3
    val d = y1 - y0 + g * y1
    val e = y3 - y0 + h * y3

    val out = ByteArray(newWidth * newHeight * 4)
    var at = 0
    for (row in 0 until newHeight) {
        val v = (row + 0.5f) / newHeight
        for (column in 0 until newWidth) {
            val u = (column + 0.5f) / newWidth
            val depth = g * u + h * v + 1
            val x = ((a * u + b * v + x0) / depth - 0.5f).coerceIn(0f, width - 1f)
            val y = ((d * u + e * v + y0) / depth - 0.5f).coerceIn(0f, height - 1f)
            val left = x.toInt()
            val top = y.toInt()
            val right = if (left < width - 1) 4 else 0
            val below = if (top < height - 1) width * 4 else 0
            // Weights out of 256.
            val alongX = ((x - left) * 256).toInt()
            val alongY = ((y - top) * 256).toInt()
            val from = (top * width + left) * 4
            for (part in 0..2) {
                val upper = (rgba[from + part].toInt() and 255) * (256 - alongX) + (rgba[from + right + part].toInt() and 255) * alongX
                val lower = (rgba[from + below + part].toInt() and 255) * (256 - alongX) +
                    (rgba[from + below + right + part].toInt() and 255) * alongX
                out[at + part] = ((upper * (256 - alongY) + lower * alongY) shr 16).toByte()
            }
            out[at + 3] = -1
            at += 4
        }
    }
    return RasterImage(newWidth, newHeight, out)
}

/** A4 and its relatives, and US Letter: the long side divided by the short one. */
internal val PAPER = listOf(1.4142f, 11f / 8.5f)
private const val PAPER_TOLERANCE = 0.04f
