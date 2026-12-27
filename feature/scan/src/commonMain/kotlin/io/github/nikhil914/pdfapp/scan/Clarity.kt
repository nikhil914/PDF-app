package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** How strokes are brought out. */
internal class Clarity(
    /** How many times darker faint strokes may become. */
    val gain: Float,
    /** Below 1, thin and grey parts of a stroke gain more than its core. */
    val lift: Float,
    /** Strokes that differ less than this from the paper are taken for grain and creases. */
    val faintest: Float = 0.08f,
    /** How far faint strokes grow towards their neighbours, from 0 to 1. */
    val thicken: Float = 0.25f,
    /** 0 leaves only grey, and more than 1 makes colours stronger. */
    val colour: Float = 1f,
    /** Keeps slight tints that otherwise count as the camera's, so that black print comes out black. */
    val keepsTint: Boolean = false,
    /** Only black and white, with a narrow edge between them. */
    val twoTone: Boolean = false,
)

/**
 * Whitens the paper and makes the writing on it darker, sharper and, where it is faint, a little thicker.
 *
 * Everything is measured as darkness, from 0 for paper to 1 for black. What is narrower than a stroke
 * is told apart from what lies beneath it, such as highlighter or a picture. Strokes are then compared
 * with the darkest ones near them, so that pencil beside print and print in a shadow both come out
 * dark, while the ground beneath stays as it is.
 */
internal fun RasterImage.clarify(paper: Paper, clarity: Clarity): RasterImage {
    val dark = darkness(paper)
    val ground = ground(dark)
    val strokes = Strokes.of(this, dark, ground)
    val out = ByteArray(rgba.size)
    val gains = FloatArray(width * 3)
    val cover = FloatArray(width)
    val under = FloatArray(width)
    val peak = FloatArray(width)
    val grain = FloatArray(width * 2)
    val lift = FloatArray(LIFT_STEPS + 1) { (it / LIFT_STEPS.toFloat()).pow(clarity.lift) }
    // Photos are never quite sharp, so an edge is wider than one pixel.
    val near = max(1, (max(width, height) / 1500f).roundToInt())
    // On a page without any dark print, the faint strokes are the writing.
    val usual = strokes.ink.values.filter { it > clarity.faintest / 2 }.sorted().let { if (it.isEmpty()) 1f else it[it.size * 3 / 4] }
    val faintest = clarity.faintest * (usual / 0.45f).coerceIn(0.5f, 1f)
    val gain = clarity.gain * (0.45f / usual).coerceIn(1f, 2f)
    val margin = max(width, height) / 297f
    var at = 0
    for (y in 0 until height) {
        paper.gain.row(y, gains)
        paper.cover.row(y, cover)
        ground.row(y, under)
        strokes.ink.row(y, peak)
        strokes.grain.row(y, grain)
        val above = if (y >= near) -near * width else 0
        val below = if (y < height - near) near * width else 0
        val fromEdge = min(y, height - 1 - y)
        for (x in 0 until width) {
            val here = y * width + x
            val value = dark[here].toInt() and 255
            val left = dark[if (x >= near) here - near else here].toInt() and 255
            val right = dark[if (x < width - near) here + near else here].toInt() and 255
            val up = dark[here + above].toInt() and 255
            val down = dark[here + below].toInt() and 255
            val most = max(value, max(max(left, right), max(up, down)))
            val least = min(value, min(min(left, right), min(up, down)))
            // Steeper edges, but nothing darker or lighter than what is there, which is what makes halos.
            val sharp = (value + (value * 4 - left - right - up - down) * SHARPEN).coerceIn(least.toFloat(), most.toFloat())

            val level = grain[x * 2]
            val noise = grain[x * 2 + 1] * 2.2f
            val base = under[x]
            val strongest = peak[x]
            val isFaint = ((FAINT - strongest) / FAINT).coerceIn(0f, 1f)
            // Shades far lighter than the ink around them are smudges, and what is as light as grain is grain.
            val foot = max(noise / 2, strongest * 0.08f)
            // Grain is gone from the mean of neighbours, but a stroke is not.
            val mean = darkness((value * 2 + left + right + up + down) / 6f) - base - level
            val present = ((mean - noise) / (noise + 0.01f)).coerceIn(0f, 1f)
            val stroke = darkness(sharp + (most - sharp) * clarity.thicken * isFaint * present) - base - level
            val before = darkness(value.toFloat()).coerceAtLeast(0f)
            val beneath = if (base <= GROUND) 0f else (base - GROUND) / (1 - GROUND)
            val after = if (stroke <= 0f) {
                min(beneath, before)
            } else {
                // Creases are fainter than anything written, so they gain less.
                val floor = max(faintest, noise * 1.5f)
                val trust = ((strongest - floor) / (floor * 1.5f)).coerceIn(0f, 1f)
                val goal = min(FULL - beneath, strongest * (1 + (gain - 1) * trust))
                val share = ((stroke - foot) / (strongest - foot).coerceAtLeast(0.02f)).coerceIn(0f, 1f)
                beneath + goal * lift[(share * LIFT_STEPS).toInt()] * present
            }
            // Nobody writes on the very edge of a sheet, but the table behind it may show there.
            val inside = min(fromEdge, min(x, width - 1 - x)) / margin
            // Bold print can be as wide as a patch, and must not come out paler than it was.
            val solid = (before - level) * ((before - 0.25f) / 0.25f).coerceIn(0f, 1f)
            var result = before + (max(after, solid) * min(inside, 1f) - before) * cover[x]
            if (clarity.twoTone) result = ((result - 0.35f) / 0.14f).coerceIn(0f, 1f)
            store(out, at, gains, x * 3, before, result, clarity, cover[x])
            at += 4
        }
    }
    if (clarity.twoTone) removeSpecks(out)
    return RasterImage(width, height, out)
}

/** Writes a pixel that was as dark as [before] and is now [after], in its own colour if it has one. */
private fun RasterImage.store(out: ByteArray, at: Int, gains: FloatArray, gain: Int, before: Float, after: Float, clarity: Clarity, cover: Float) {
    out[at + 3] = -1
    val grey = 1 - after
    if (clarity.colour == 0f || clarity.twoTone) {
        val value = (grey * 255 + 0.5f).toInt().toByte()
        out[at] = value
        out[at + 1] = value
        out[at + 2] = value
        return
    }
    val red = (rgba[at].toInt() and 255) * gains[gain]
    val green = (rgba[at + 1].toInt() and 255) * gains[gain + 1]
    val blue = (rgba[at + 2].toInt() and 255) * gains[gain + 2]
    val chroma = max(red, max(green, blue)) - min(red, min(green, blue))
    val from = if (clarity.keepsTint) 0.04f else 0.09f
    // Pictures keep the faintest tints as well.
    val strength = (((chroma - from) / 0.1f).coerceIn(0f, 1f) * cover + 1 - cover) * clarity.colour
    // Ink takes light away, so a darker stroke takes away more of the same colours.
    val scale = after / max(before, 0.03f)
    fun part(value: Float): Byte {
        val coloured = 1 - (1 - min(value, 1f)) * scale
        return ((grey + (coloured - grey) * strength).coerceIn(0f, 1f) * 255 + 0.5f).toInt().toByte()
    }
    out[at] = part(red)
    out[at + 1] = part(green)
    out[at + 2] = part(blue)
}

/** How dark each pixel is next to the paper around it. Read it with [darkness]. */
private fun RasterImage.darkness(paper: Paper): ByteArray {
    val out = ByteArray(width * height)
    val gains = FloatArray(width * 3)
    var at = 0
    for (y in 0 until height) {
        paper.gain.row(y, gains)
        for (x in 0 until width) {
            val light = (rgba[at].toInt() and 255) * gains[x * 3] * 0.299f +
                (rgba[at + 1].toInt() and 255) * gains[x * 3 + 1] * 0.587f +
                (rgba[at + 2].toInt() and 255) * gains[x * 3 + 2] * 0.114f
            out[at shr 2] = ((1 - light) * BLACK + WHITE + 0.5f).toInt().coerceIn(0, 255).toByte()
            at += 4
        }
    }
    return out
}

/** From a stored value to 0 for paper and 1 for black. Grain can be lighter than paper, so there is room below. */
private fun darkness(stored: Float) = (stored - WHITE) / BLACK

/** What is left when everything narrower than a bold stroke is taken away: highlighter, pictures and stains. */
private fun RasterImage.ground(dark: ByteArray): Grid {
    val millimetre = max(width, height) / 297f
    val cell = max(1, (millimetre / 2).toInt())
    val reach = (millimetre * 1.2f / cell).roundToInt().coerceAtLeast(1)
    val columns = (width + cell - 1) / cell
    val rows = (height + cell - 1) / cell
    val lightest = FloatArray(columns * rows) { index ->
        val left = index % columns * cell
        val top = index / columns * cell
        var least = 255
        for (y in top until min(top + cell, height)) for (x in left until min(left + cell, width)) least = min(least, dark[y * width + x].toInt() and 255)
        darkness(least.toFloat()).coerceAtLeast(0f)
    }
    // One step further on the way back, or the rim of a dark area would pass for a stroke.
    return Grid(columns, rows, cell, lightest).spread(reach) { a, b -> if (a < b) a else b }.spread(reach + 1) { a, b -> if (a > b) a else b }
}

private class Strokes(
    /** How dark the darkest strokes are in each part of the page. */
    val ink: Grid,
    /** The darkness of empty paper there, and how far its grain strays from that. */
    val grain: Grid,
) {
    companion object {
        fun of(image: RasterImage, dark: ByteArray, ground: Grid): Strokes {
            val width = image.width
            val height = image.height
            val cell = max(6, max(width, height) / 90)
            val columns = (width + cell - 1) / cell
            val rows = (height + cell - 1) / cell
            val line = FloatArray(width)
            val peaks = FloatArray(columns * rows)
            val grain = FloatArray(columns * rows * 2)
            val counts = Array(columns) { IntArray(256) }
            for (row in 0 until rows) {
                for (count in counts) count.fill(0)
                // Every other row is enough to know them by.
                for (y in row * cell until min((row + 1) * cell, height) step 2) {
                    ground.row(y, line)
                    for (x in 0 until width) {
                        val stroke = (dark[y * width + x].toInt() and 255) - (line[x] * BLACK).toInt()
                        counts[x / cell][max(0, stroke)]++
                    }
                }
                for (column in 0 until columns) {
                    val index = row * columns + column
                    val total = counts[column].sum()
                    peaks[index] = darkness(percentile(counts[column], total, 0.985f).toFloat()).coerceAtLeast(0f)
                    // Writing seldom covers half of a place, so the lighter part is all paper.
                    val middle = percentile(counts[column], total, 0.45f).coerceAtMost(WHITE + 25)
                    val light = percentile(counts[column], total, 0.1f).coerceAtMost(middle)
                    grain[index * 2] = darkness(middle.toFloat())
                    grain[index * 2 + 1] = (middle - light) / 1.2f / BLACK
                }
            }
            // What little shows between the letters can look cleaner than it is.
            for (part in 0..1) {
                val usual = grain.filterIndexed { index, _ -> index % 2 == part }.sorted()[columns * rows / 2]
                for (index in part until grain.size step 2) grain[index] = max(grain[index], usual)
            }
            return Strokes(
                Grid(columns, rows, cell, peaks).spread(1) { a, b -> if (a > b) a else b }.smooth(),
                Grid(columns, rows, cell, grain, 2).smooth(),
            )
        }
    }
}

/** Turns dots white that are smaller than any full stop. */
private fun RasterImage.removeSpecks(out: ByteArray) {
    val limit = (max(width, height) / 1700f).let { it * it }.toInt()
    if (limit < 1) return
    val seen = BooleanArray(width * height) { out[it * 4].toInt() and 255 > 200 }
    val shape = IntArray(width * height)
    for (start in seen.indices) {
        if (seen[start]) continue
        var end = 0
        var next = 0
        shape[end++] = start
        seen[start] = true
        while (next < end) {
            val at = shape[next++]
            val x = at % width
            val y = at / width
            for (row in max(0, y - 1)..min(height - 1, y + 1)) for (column in max(0, x - 1)..min(width - 1, x + 1)) {
                val other = row * width + column
                if (seen[other]) continue
                seen[other] = true
                shape[end++] = other
            }
        }
        if (end <= limit) for (index in 0 until end) for (part in 0..2) out[shape[index] * 4 + part] = -1
    }
}

private const val LIFT_STEPS = 512

/** How white and black are stored. */
private const val WHITE = 25
private const val BLACK = 230f

private const val SHARPEN = 0.6f

/** Strokes at least this dark need no thickening. */
private const val FAINT = 0.5f

/** Darkness of the ground that still counts as white. */
private const val GROUND = 0.05f

/** Print is seldom fully black, and neither is a good copy of it. */
private const val FULL = 0.94f
