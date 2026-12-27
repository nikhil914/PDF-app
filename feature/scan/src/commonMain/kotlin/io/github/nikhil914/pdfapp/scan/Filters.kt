package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlinx.serialization.Serializable
import kotlin.math.max

/** Ways to make a photo of paper look like the paper, in the order they are offered. */
@Serializable
enum class ScanFilter {
    /** Text first: dark and sharp on white, with stamps, signatures and highlighter in their colours. */
    Auto,

    /** The same with every colour kept, and stronger. */
    Colour,
    BlackAndWhite,
    Grey,

    /** Pencil, carbon copies and worn receipts. */
    FaintText,

    /** Evens out light and colour and keeps every shade, for pages that are mostly pictures. */
    Photo,
    Original,
}

internal fun RasterImage.filtered(filter: ScanFilter): RasterImage {
    if (filter == ScanFilter.Original) return this
    val paper = Paper.of(this)
    return when (filter) {
        ScanFilter.Auto -> if (paper.share < MOSTLY_PAPER) asPhoto(paper) else clarify(paper, Clarity(gain = 4f, lift = 0.75f))
        ScanFilter.Colour -> clarify(paper, Clarity(gain = 2f, lift = 0.85f, colour = 1.3f, keepsTint = true))
        ScanFilter.BlackAndWhite -> clarify(paper, Clarity(gain = 9f, lift = 0.7f, faintest = 0.12f, twoTone = true))
        ScanFilter.Grey -> clarify(paper, Clarity(gain = 4f, lift = 0.75f, colour = 0f))
        ScanFilter.FaintText -> clarify(paper, Clarity(gain = 7f, lift = 0.65f, faintest = 0.045f, thicken = 0.35f))
        else -> asPhoto(paper)
    }
}

/** The same picture with neither side longer than [maxSide]. Each new pixel is the mean of those it covers. */
internal fun RasterImage.shrunk(maxSide: Int): RasterImage {
    val longest = max(width, height)
    if (longest <= maxSide) return this
    val columns = max(1, width * maxSide / longest)
    val rows = max(1, height * maxSide / longest)
    val out = ByteArray(columns * rows * 4)
    for (row in 0 until rows) {
        val top = row * height / rows
        val bottom = max(top + 1, (row + 1) * height / rows)
        for (column in 0 until columns) {
            val left = column * width / columns
            val right = max(left + 1, (column + 1) * width / columns)
            val at = (row * columns + column) * 4
            for (part in 0..3) {
                var sum = 0
                for (y in top until bottom) for (x in left until right) sum += rgba[(y * width + x) * 4 + part].toInt() and 255
                out[at + part] = (sum / ((bottom - top) * (right - left))).toByte()
            }
        }
    }
    return RasterImage(columns, rows, out)
}

/**
 * Makes everything lighter or darker by [brightness], and light and dark parts more or less different
 * by [contrast]. Both run from -1 to 1, and 0 changes nothing.
 */
internal fun RasterImage.adjusted(brightness: Float, contrast: Float): RasterImage {
    if (brightness == 0f && contrast == 0f) return this
    val (scale, shift) = adjustment(brightness, contrast)
    val table = ByteArray(256) { (it * scale + shift + 0.5f).toInt().coerceIn(0, 255).toByte() }
    return RasterImage(width, height, ByteArray(rgba.size) { if (it and 3 == 3) -1 else table[rgba[it].toInt() and 255] })
}

/** What a colour value from 0 to 255 is multiplied with, and what is then added. */
internal fun adjustment(brightness: Float, contrast: Float): Pair<Float, Float> {
    val scale = if (contrast >= 0) 1 + contrast * 1.5f else 1 + contrast * 0.7f
    return scale to 127.5f * (1 - scale) + brightness * 110
}

/** Uses the full range from black to white, without favouring paper, and takes out the tint of the lamp if there is paper to tell it by. */
private fun RasterImage.asPhoto(paper: Paper): RasterImage {
    val counts = IntArray(256)
    var total = 0
    for (index in 0 until width * height step max(1, width * height / SAMPLES)) {
        counts[luma(index * 4)]++
        total++
    }
    // Never so far that a dull picture turns harsh.
    val dark = percentile(counts, total, 0.01f).coerceAtMost(70)
    val light = percentile(counts, total, 0.99f).coerceAtLeast(80)
    val (red, green, blue) = List(3) { part ->
        val gain = if (paper.share > SOME_PAPER) 1 / paper.tint[part] else 1f
        IntArray(256) { ((it * gain - dark) * 255 / (light - dark)).toInt().coerceIn(0, 255) }
    }
    val out = ByteArray(rgba.size)
    for (at in rgba.indices step 4) {
        val r = red[rgba[at].toInt() and 255]
        val g = green[rgba[at + 1].toInt() and 255]
        val b = blue[rgba[at + 2].toInt() and 255]
        val grey = (r * 77 + g * 151 + b * 28) shr 8
        out[at] = (grey + (r - grey) * 11 / 10).coerceIn(0, 255).toByte()
        out[at + 1] = (grey + (g - grey) * 11 / 10).coerceIn(0, 255).toByte()
        out[at + 2] = (grey + (b - grey) * 11 / 10).coerceIn(0, 255).toByte()
        out[at + 3] = -1
    }
    return RasterImage(width, height, out)
}

/** The value that [share] of all [total] counted values stay below. */
internal fun percentile(counts: IntArray, total: Int, share: Float): Int {
    var left = (total * share).toInt()
    for (value in counts.indices) {
        left -= counts[value]
        if (left < 0) return value
    }
    return counts.lastIndex
}

private const val SAMPLES = 100_000

/** Below this share of the page, whitening the paper would do more harm than good. */
private const val MOSTLY_PAPER = 0.4f
private const val SOME_PAPER = 0.25f
