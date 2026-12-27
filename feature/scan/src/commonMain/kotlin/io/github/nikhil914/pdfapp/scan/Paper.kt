package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Values on a coarse grid of [cell] pixels, with [depth] of them in each place, read between the places as well. */
internal class Grid(val columns: Int, val rows: Int, val cell: Int, val values: FloatArray, private val depth: Int = 1) {
    private val line = FloatArray(columns * depth)

    // The same for every row, so worked out once for a width.
    private var lefts = IntArray(0)
    private var parts = FloatArray(0)

    /** Fills [out] with the values for each pixel of the row at [y]. */
    fun row(y: Int, out: FloatArray) {
        val width = out.size / depth
        if (lefts.size != width) prepare(width)
        val down = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
        val size = columns * depth
        val top = down.toInt() * size
        val bottom = min(down.toInt() + 1, rows - 1) * size
        val along = down - down.toInt()
        for (index in 0 until size) line[index] = values[top + index] + (values[bottom + index] - values[top + index]) * along
        var at = 0
        for (x in 0 until width) {
            val left = lefts[x]
            val part = parts[x]
            for (index in left until left + depth) {
                val from = line[index]
                out[at++] = if (part == 0f) from else from + (line[index + depth] - from) * part
            }
        }
    }

    private fun prepare(width: Int) {
        lefts = IntArray(width)
        parts = FloatArray(width)
        for (x in 0 until width) {
            val across = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
            lefts[x] = across.toInt() * depth
            parts[x] = across - across.toInt()
        }
    }

    /** Each place gets what [pick] makes of the places at most [reach] away along rows, and then along columns. */
    inline fun spread(reach: Int, pick: (Float, Float) -> Float): Grid {
        val across = FloatArray(values.size)
        for (index in values.indices) {
            val column = index % columns
            val start = index - column
            var best = values[index]
            for (other in start + max(0, column - reach)..start + min(columns - 1, column + reach)) best = pick(best, values[other])
            across[index] = best
        }
        val out = FloatArray(values.size)
        for (row in 0 until rows) {
            val start = row * columns
            across.copyInto(out, start, start, start + columns)
            for (other in max(0, row - reach)..min(rows - 1, row + reach)) {
                val from = other * columns
                for (column in 0 until columns) out[start + column] = pick(out[start + column], across[from + column])
            }
        }
        return Grid(columns, rows, cell, out)
    }

    /** Lightens what is dark and at most twice [reach] wide. Dark areas that run off the grid count as going on there. */
    fun withoutStrokes(reach: Int): Grid {
        val rim = reach * 2
        val wide = columns + rim * 2
        val high = rows + rim * 2
        val room = FloatArray(wide * high) { values[(it / wide - rim).coerceIn(0, rows - 1) * columns + (it % wide - rim).coerceIn(0, columns - 1)] }
        val closed = Grid(wide, high, cell, room).spread(reach) { a, b -> if (a > b) a else b }.spread(reach) { a, b -> if (a < b) a else b }.values
        return Grid(columns, rows, cell, FloatArray(values.size) { closed[(it / columns + rim) * wide + it % columns + rim] })
    }

    /** The mean of each place and its neighbours. */
    fun smooth(): Grid = Grid(columns, rows, cell, FloatArray(values.size) { index ->
        val row = index / depth / columns
        val column = index / depth % columns
        var sum = 0f
        var count = 0
        for (y in max(0, row - 1)..min(rows - 1, row + 1)) for (x in max(0, column - 1)..min(columns - 1, column + 1)) {
            sum += values[(y * columns + x) * depth + index % depth]
            count++
        }
        sum / count
    }, depth)
}

/** What empty paper looks like in each part of a photo. */
internal class Paper private constructor(
    /** What red, green and blue have to be multiplied with for paper to come out as 1. */
    val gain: Grid,
    /** 1 where there is paper and 0 where a picture covers it. */
    val cover: Grid,
    /** Red, green and blue of most of the paper, where 1 is without colour. */
    val tint: FloatArray,
) {
    /** How much of the photo is paper, from 0 to 1. */
    val share: Float = cover.values.average().toFloat()

    companion object {
        private const val CELLS = 28

        fun of(image: RasterImage): Paper {
            val cell = max(8, max(image.width, image.height) / CELLS)
            val columns = (image.width + cell - 1) / cell
            val rows = (image.height + cell - 1) / cell
            val cells = FloatArray(columns * rows * 3)
            for (row in 0 until rows) for (column in 0 until columns) {
                image.brightest(column * cell, row * cell, cell, cells, (row * columns + column) * 3)
            }
            val levels = FloatArray(columns * rows) { level(cells, it * 3) }
            val usual = levels.sortedArray()[levels.size * 3 / 4]
            val bright = levels.indices.filter { levels[it] >= usual * DARK }
            val tint = FloatArray(3) { part -> bright.map { cells[it * 3 + part] / levels[it] }.sorted()[bright.size / 2] }
            val known = whatIsPaper(cells, levels, usual, tint, columns, rows)
            val light = Grid(columns, rows, cell, bridge(cells, known, columns, rows), 3).smooth()
            val covered = shadows(cells, levels, light.values, known, columns, rows)
            val gain = Grid(columns, rows, cell, FloatArray(light.values.size) { 1 / light.values[it] }, 3)
            val cover = Grid(columns, rows, cell, FloatArray(known.size) { if (covered[it]) 1f else 0f })
            return Paper(image.shaded(gain, cover), cover, tint)
        }

        /**
         * Adds paper that lies in a deep shadow to what is [known] to be paper. A shadow has the colour of
         * the paper, takes the same share of the light everywhere and ends on lit paper, which a part of a
         * picture seldom does.
         */
        private fun shadows(cells: FloatArray, levels: FloatArray, light: FloatArray, known: BooleanArray, columns: Int, rows: Int): BooleanArray {
            val out = known.copyOf()
            val shares = FloatArray(levels.size) { levels[it] / level(light, it * 3) }
            val open = BooleanArray(levels.size) { index ->
                !known[index] && shares[index] in DEEPEST..1f &&
                    (0..2).all { abs(cells[index * 3 + it] / light[index * 3 + it] / shares[index] - 1) < TINT }
            }
            for (start in open.indices) {
                if (!open[start]) continue
                val area = arrayListOf(start)
                open[start] = false
                var next = 0
                var lit = 0
                var other = 0
                while (next < area.size) {
                    val at = area[next++]
                    val column = at % columns
                    for (beside in intArrayOf(if (column > 0) at - 1 else -1, if (column < columns - 1) at + 1 else -1, at - columns, at + columns)) {
                        if (beside !in open.indices) continue
                        if (open[beside]) {
                            open[beside] = false
                            area += beside
                        } else if (known[beside]) {
                            lit++
                        } else if (beside !in area) {
                            other++
                        }
                    }
                }
                val sorted = area.map { shares[it] }.sorted()
                if (area.size >= 4 && lit > other * 2 && sorted[area.size * 3 / 4] < sorted[area.size / 4] * EVEN) for (index in area) out[index] = true
            }
            return out
        }

        /**
         * Follows the edges of shadows, which are much sharper than the cells of [gain]. What is darker than
         * the paper around it, wider than a stroke and without a colour of its own is taken for shade.
         */
        private fun RasterImage.shaded(gain: Grid, cover: Grid): Grid {
            val millimetre = max(width, height) / 297f
            val cell = max(2, (millimetre / 2).toInt())
            val columns = (width + cell - 1) / cell
            val rows = (height + cell - 1) / cell
            val brightest = FloatArray(columns * rows)
            val colours = FloatArray(columns * rows * 2)
            val gains = FloatArray(width * 3)
            for (y in 0 until height - 1 step 2) {
                gain.row(y, gains)
                val row = y / cell * columns
                for (x in 0 until width - 1 step 2) {
                    val at = (y * width + x) * 4
                    val below = at + width * 4
                    // Four pixels together have half the grain of one.
                    fun part(index: Int) = ((rgba[at + index].toInt() and 255) + (rgba[at + 4 + index].toInt() and 255) +
                        (rgba[below + index].toInt() and 255) + (rgba[below + 4 + index].toInt() and 255)) / 4f * gains[x * 3 + index]
                    val red = part(0)
                    val green = part(1)
                    val blue = part(2)
                    val light = 0.299f * red + 0.587f * green + 0.114f * blue
                    val index = row + x / cell
                    if (light <= brightest[index]) continue
                    brightest[index] = light
                    colours[index * 2] = max(red, max(green, blue)) - min(red, min(green, blue))
                    colours[index * 2 + 1] = max(red, max(green, blue))
                }
            }
            val stroke = (millimetre * 1.2f / cell).roundToInt().coerceAtLeast(1)
            val large = (millimetre * 6 / cell).roundToInt().coerceAtLeast(2)
            val paper = Grid(columns, rows, cell, brightest).withoutStrokes(stroke)
            val wide = paper.withoutStrokes(large).values
            val covers = FloatArray(width)
            val chroma = Grid(columns, rows, cell, colours, 2).smooth().values
            val coarse = FloatArray(width * 3)
            val out = FloatArray(columns * rows * 3)
            for (row in 0 until rows) {
                gain.row(min(row * cell + cell / 2, height - 1), coarse)
                cover.row(min(row * cell + cell / 2, height - 1), covers)
                for (column in 0 until columns) {
                    val index = row * columns + column
                    val x = min(column * cell + cell / 2, width - 1)
                    val near = paper.values[index] - paper.halfStep(row, column)
                    val light = if (near > SLIGHT || wide[index] < paper.values[index] * 1.3f) near else wide[index]
                    val plain = ((0.22f - chroma[index * 2] / max(chroma[index * 2 + 1], 0.01f)) / 0.08f).coerceIn(0f, 1f) * (covers[x] * 2 - 1).coerceAtLeast(0f)
                    val shade = if (light < DEEPEST) 1f else 1 + (min(light, 1f) - 1) * plain
                    for (part in 0..2) out[index * 3 + part] = coarse[x * 3 + part] / shade
                }
            }
            return Grid(columns, rows, cell, out, 3)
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

        /**
         * Which cells show paper. A picture or a bold heading can fill a whole cell, and would be bleached
         * if it were taken for paper. Light falls off slowly over a sheet, so paper is what lies near the
         * smooth surface through most of the bright cells, or, in a shadow, what has exactly its tint.
         */
        private fun whatIsPaper(cells: FloatArray, levels: FloatArray, usual: Float, tint: FloatArray, columns: Int, rows: Int): BooleanArray {
            val distance = FloatArray(levels.size) { index -> (0..2).maxOf { part -> abs(cells[index * 3 + part] / levels[index] - tint[part]) } }
            var chosen = levels.indices.filter { levels[it] >= usual * DARK && distance[it] < TINT }
            var surface = FloatArray(levels.size) { usual }
            repeat(4) {
                surface = surfaceThrough(chosen, levels, columns) ?: return@repeat
                chosen = levels.indices.filter { distance[it] < TINT && levels[it] / surface[it] in 0.86f..1.2f }
            }
            val near = BooleanArray(levels.size) {
                levels[it] >= usual * DARK && distance[it] < TINT && (levels[it] >= surface[it] * 0.84f || distance[it] < SAME_TINT)
            }
            // A cell that stands alone among others is part of a picture that happens to be pale there.
            return BooleanArray(levels.size) { index ->
                val row = index / columns
                val column = index % columns
                var around = 0
                var alike = 0
                for (y in max(0, row - 1)..min(rows - 1, row + 1)) for (x in max(0, column - 1)..min(columns - 1, column + 1)) {
                    around++
                    if (near[y * columns + x]) alike++
                }
                near[index] && alike * 5 >= around * 3
            }
        }

        /** The level everywhere, from a curved surface laid through the [chosen] cells by least squares. */
        private fun surfaceThrough(chosen: List<Int>, levels: FloatArray, columns: Int): FloatArray? {
            if (chosen.size < 12) return null
            fun terms(index: Int): DoubleArray {
                val x = (index % columns) / columns.toDouble()
                val y = (index / columns) / columns.toDouble()
                return doubleArrayOf(1.0, x, y, x * x, x * y, y * y)
            }
            val sums = Array(6) { DoubleArray(7) }
            for (index in chosen) {
                val terms = terms(index)
                for (row in 0..5) {
                    for (column in 0..5) sums[row][column] += terms[row] * terms[column]
                    sums[row][6] += terms[row] * levels[index]
                }
            }
            for (column in 0..5) {
                val pivot = (column..5).maxBy { abs(sums[it][column]) }
                sums[column] = sums[pivot].also { sums[pivot] = sums[column] }
                if (abs(sums[column][column]) < 1e-9) return null
                for (row in 0..5) if (row != column) {
                    val factor = sums[row][column] / sums[column][column]
                    for (at in column..6) sums[row][at] -= factor * sums[column][at]
                }
            }
            return FloatArray(levels.size) { index ->
                val terms = terms(index)
                (0..5).sumOf { terms[it] * sums[it][6] / sums[it][it] }.toFloat().coerceAtLeast(1f)
            }
        }

        /**
         * How much lighter the lightest pixel of a place is than its middle, where a shadow begins or ends.
         * Without this, a thin dark line would follow every shadow.
         */
        private fun Grid.halfStep(row: Int, column: Int): Float {
            fun value(row: Int, column: Int) = values[row.coerceIn(0, rows - 1) * columns + column.coerceIn(0, columns - 1)]
            val slope = abs(value(row, column + 1) - value(row, column - 1)) + abs(value(row + 1, column) - value(row - 1, column))
            return if (slope < 0.06f) 0f else slope / 4
        }

        /** Other cells take the paper around them. */
        private fun bridge(cells: FloatArray, known: BooleanArray, columns: Int, rows: Int): FloatArray {
            if (known.none { it }) return cells
            val out = cells.copyOf()
            for (row in 0 until rows) for (column in 0 until columns) {
                if (known[row * columns + column]) continue
                var reach = 1
                var found = 0
                val sum = FloatArray(3)
                while (found == 0) {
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

        private const val DARK = 0.5f

        /** What is left of the light in the deepest shadow that can still be told from black print. */
        private const val DEEPEST = 0.22f

        /** Below this, only large areas are taken for shade, or dark logos would vanish. */
        private const val SLIGHT = 0.75f

        /** How much lighter some parts of one shadow may be than others. */
        private const val EVEN = 1.5f
        private const val TINT = 0.09f
        private const val SAME_TINT = 0.035f
    }
}

internal fun RasterImage.luma(at: Int): Int =
    ((rgba[at].toInt() and 255) * 77 + (rgba[at + 1].toInt() and 255) * 151 + (rgba[at + 2].toInt() and 255) * 28) shr 8
