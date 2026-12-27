package io.github.nikhil914.pdfapp.ocr

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Samples [width] by [height] pixels of the picture into three planes, blue, green and red, from -1 to 1.
 * The first pixel covers the parallelogram at ([x], [y]) with the sides ([rightX], [rightY]) and
 * ([downX], [downY]); the others follow from there. Pixels beyond the edge repeat the edge.
 */
internal fun RasterImage.sample(
    x: Float,
    y: Float,
    rightX: Float,
    rightY: Float,
    downX: Float,
    downY: Float,
    width: Int,
    height: Int,
): FloatArray {
    val planes = FloatArray(3 * width * height)
    // Shrinking averages several points, or thin strokes would fall between the samples.
    val across = pointsFor(hypot(rightX, rightY))
    val along = pointsFor(hypot(downX, downY))
    val scale = 2f / (255f * across * along)
    for (row in 0 until height) {
        for (column in 0 until width) {
            var red = 0f
            var green = 0f
            var blue = 0f
            for (i in 0 until along) {
                val down = row + (i + 0.5f) / along
                for (j in 0 until across) {
                    val right = column + (j + 0.5f) / across
                    val atX = (x + right * rightX + down * downX - 0.5f).coerceIn(0f, this.width - 1f)
                    val atY = (y + right * rightY + down * downY - 0.5f).coerceIn(0f, this.height - 1f)
                    val left = atX.toInt()
                    val top = atY.toInt()
                    val towardsRight = atX - left
                    val towardsBottom = atY - top
                    val stepRight = if (left + 1 < this.width) 4 else 0
                    val stepDown = if (top + 1 < this.height) this.width * 4 else 0
                    val at = (top * this.width + left) * 4
                    val a = (1 - towardsRight) * (1 - towardsBottom)
                    val b = towardsRight * (1 - towardsBottom)
                    val c = (1 - towardsRight) * towardsBottom
                    val d = towardsRight * towardsBottom
                    red += a * level(at) + b * level(at + stepRight) + c * level(at + stepDown) + d * level(at + stepRight + stepDown)
                    green += a * level(at + 1) + b * level(at + stepRight + 1) + c * level(at + stepDown + 1) +
                        d * level(at + stepRight + stepDown + 1)
                    blue += a * level(at + 2) + b * level(at + stepRight + 2) + c * level(at + stepDown + 2) +
                        d * level(at + stepRight + stepDown + 2)
                }
            }
            val to = row * width + column
            planes[to] = blue * scale - 1
            planes[width * height + to] = green * scale - 1
            planes[2 * width * height + to] = red * scale - 1
        }
    }
    return planes
}

private fun pointsFor(step: Float): Int = ceil(step - 0.25f).toInt().coerceIn(1, 4)

private fun RasterImage.level(index: Int): Float = (rgba[index].toInt() and 255).toFloat()
