package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

@Serializable
enum class ScanFilter { Colour, Grey, BlackAndWhite, Original }

/** Takes away shadows and the tint of the light by comparing each place with the paper around it. */
internal fun RasterImage.filtered(filter: ScanFilter): RasterImage {
    if (filter == ScanFilter.Original) return this
    val paper = Paper.of(this)
    val out = ByteArray(rgba.size)
    val light = FloatArray(width * 3)
    var at = 0
    for (y in 0 until height) {
        paper.row(y, light)
        for (x in 0 until width) {
            val red = (rgba[at].toInt() and 255) / light[x * 3]
            val green = (rgba[at + 1].toInt() and 255) / light[x * 3 + 1]
            val blue = (rgba[at + 2].toInt() and 255) / light[x * 3 + 2]
            if (filter == ScanFilter.Colour) {
                out[at] = tone(red, INK, WHITE)
                out[at + 1] = tone(green, INK, WHITE)
                out[at + 2] = tone(blue, INK, WHITE)
            } else {
                val grey = 0.299f * red + 0.587f * green + 0.114f * blue
                // A narrow ramp and not a hard step, so that letters keep smooth edges.
                val value = if (filter == ScanFilter.Grey) tone(grey, INK, WHITE) else tone(grey, 0.6f, 0.76f)
                out[at] = value
                out[at + 1] = value
                out[at + 2] = value
            }
            out[at + 3] = -1
            at += 4
        }
    }
    return RasterImage(width, height, out)
}

private fun tone(value: Float, black: Float, white: Float): Byte =
    (((value - black) / (white - black)).coerceIn(0f, 1f) * 255 + 0.5f).toInt().toByte()

/** How bright empty paper is in each part of a picture, on a coarse grid. */
private class Paper(private val columns: Int, private val rows: Int, private val cell: Int, private val light: FloatArray, private val width: Int) {
    /** Fills [out] with red, green and blue for each pixel of the row at [y]. */
    fun row(y: Int, out: FloatArray) {
        val down = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
        val top = down.toInt()
        val bottom = min(top + 1, rows - 1)
        val alongY = down - top
        for (x in 0 until width) {
            val across = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
            val left = across.toInt()
            val right = min(left + 1, columns - 1)
            val alongX = across - left
            for (part in 0..2) {
                val upper = light[(top * columns + left) * 3 + part] * (1 - alongX) + light[(top * columns + right) * 3 + part] * alongX
                val lower = light[(bottom * columns + left) * 3 + part] * (1 - alongX) + light[(bottom * columns + right) * 3 + part] * alongX
                out[x * 3 + part] = upper * (1 - alongY) + lower * alongY
            }
        }
    }

    companion object {
        private const val CELLS = 28

        fun of(image: RasterImage): Paper {
            val cell = max(8, max(image.width, image.height) / CELLS)
            val columns = (image.width + cell - 1) / cell
            val rows = (image.height + cell - 1) / cell
            val cells = FloatArray(columns * rows * 3)
            for (row in 0 until rows) for (column in 0 until columns) image.brightest(column * cell, row * cell, cell, cells, (row * columns + column) * 3)
            val usual = usualLevel(cells)
            return Paper(columns, rows, cell, smooth(bridge(cells, columns, rows, usual), columns, rows), image.width)
        }

        /** The mean colour of the bright pixels in a cell, which is paper wherever some of it shows between the letters. */
        private fun RasterImage.brightest(left: Int, top: Int, cell: Int, out: FloatArray, at: Int) {
            val right = min(left + cell, width)
            val bottom = min(top + cell, height)
            val step = max(1, cell / 32)
            var peak = 0
            for (y in top until bottom step step) for (x in left until right step step) peak = max(peak, luma((y * width + x) * 4))
            var count = 0
            val limit = peak * 9 / 10
            for (y in top until bottom step step) for (x in left until right step step) {
                val from = (y * width + x) * 4
                if (luma(from) < limit) continue
                for (part in 0..2) out[at + part] += (rgba[from + part].toInt() and 255).toFloat()
                count++
            }
            for (part in 0..2) out[at + part] = max(1f, out[at + part] / count)
        }

        private fun level(cells: FloatArray, at: Int) = 0.299f * cells[at] + 0.587f * cells[at + 1] + 0.114f * cells[at + 2]

        private fun usualLevel(cells: FloatArray): Float {
            val levels = FloatArray(cells.size / 3) { level(cells, it * 3) }.apply { sort() }
            return levels[levels.size * 3 / 4]
        }

        /**
         * A dark photo or a bold heading can fill a whole cell. Such a cell takes the paper around it,
         * or the dark part would be bleached.
         */
        private fun bridge(cells: FloatArray, columns: Int, rows: Int, usual: Float): FloatArray {
            val known = BooleanArray(columns * rows) { level(cells, it * 3) >= usual * DARK }
            if (known.none { it }) return cells
            val out = cells.copyOf()
            for (row in 0 until rows) for (column in 0 until columns) {
                if (known[row * columns + column]) continue
                var reach = 1
                var found = 0
                val sum = FloatArray(3)
                while (found == 0 && reach <= max(columns, rows)) {
                    for (y in max(0, row - reach)..min(rows - 1, row + reach)) for (x in max(0, column - reach)..min(columns - 1, column + reach)) {
                        if (!known[y * columns + x]) continue
                        for (part in 0..2) sum[part] += cells[(y * columns + x) * 3 + part]
                        found++
                    }
                    reach++
                }
                for (part in 0..2) out[(row * columns + column) * 3 + part] = sum[part] / found
            }
            return out
        }

        private fun smooth(cells: FloatArray, columns: Int, rows: Int): FloatArray = FloatArray(cells.size) { index ->
            val row = index / 3 / columns
            val column = index / 3 % columns
            var sum = 0f
            var count = 0
            for (y in max(0, row - 1)..min(rows - 1, row + 1)) for (x in max(0, column - 1)..min(columns - 1, column + 1)) {
                sum += cells[(y * columns + x) * 3 + index % 3]
                count++
            }
            sum / count
        }

        private const val DARK = 0.55f
    }
}

internal fun RasterImage.luma(at: Int): Int =
    ((rgba[at].toInt() and 255) * 77 + (rgba[at + 1].toInt() and 255) * 151 + (rgba[at + 2].toInt() and 255) * 28) shr 8

private const val INK = 0.12f
private const val WHITE = 0.92f
