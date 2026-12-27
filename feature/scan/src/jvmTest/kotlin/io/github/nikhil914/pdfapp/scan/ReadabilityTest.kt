package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadabilityTest {
    /** How well print can be read, all from 0 to 1. */
    private class Reading(
        /** How much darker strokes are than the paper between them. */
        val contrast: Float,
        /** The share of all strokes that can still be seen. */
        val kept: Float,
        /** The share of the paper away from any stroke that has something dark on it. */
        val dirt: Float,
        /** The share of the gaps inside and between letters that has filled up. */
        val filled: Float,
    ) {
        override fun toString() = "contrast %.2f kept %.3f dirt %.4f filled %.3f".format(contrast, kept, dirt, filled)
    }

    private fun read(image: RasterImage, print: RasterImage): Reading {
        val width = image.width
        val height = image.height
        fun dark(of: RasterImage, x: Int, y: Int) = 1 - of.luma((y * width + x) * 4) / 255f
        val strokes = ArrayList<Float>()
        val papers = ArrayList<Float>()
        var seen = 0
        var dirty = 0
        var gaps = 0
        var full = 0
        for (y in 12 until height - 12 step 2) for (x in 12 until width - 12 step 2) {
            val truth = dark(print, x, y)
            if (truth > 0.9f) {
                // The cut can be a pixel off.
                var darkest = 0f
                for (row in y - 1..y + 1) for (column in x - 1..x + 1) darkest = max(darkest, dark(image, column, row))
                strokes += darkest
                if (darkest > 0.35f) seen++
                continue
            }
            if (truth > 0f) continue
            var nearest = 9
            for (reach in intArrayOf(3, 8)) {
                if (nearest < 9) break
                for (row in y - reach..y + reach step reach) for (column in x - reach..x + reach step reach) if (dark(print, column, row) > 0.5f) nearest = min(nearest, reach)
            }
            val here = dark(image, x, y)
            if (nearest == 9) {
                papers += here
                if (here > 0.25f) dirty++
            } else if (nearest == 3) {
                gaps++
                if (here > 0.5f) full++
            }
        }
        strokes.sort()
        papers.sort()
        return Reading(strokes[strokes.size / 2] - papers[papers.size / 2], seen / strokes.size.toFloat(), dirty / papers.size.toFloat(), full / gaps.toFloat())
    }

    @Test
    fun hardPagesCanBeRead() {
        val faults = ArrayList<String>()
        for (page in HardPage.entries) {
            val scanned = page.scanned()
            val print = page.print(scanned.width, scanned.height)
            val before = read(scanned, print).contrast
            val shown = arrayListOf(scanned)
            for (filter in listOf(ScanFilter.Auto, ScanFilter.BlackAndWhite, ScanFilter.Grey, ScanFilter.FaintText)) {
                val clean = scanned.filtered(filter)
                if (filter == ScanFilter.Auto || filter == ScanFilter.BlackAndWhite) shown += clean
                val after = read(clean, print)
                println("%-14s %-14s %s, was %.2f".format(page, filter, after, before))
                val good = after.contrast > 0.8f && after.contrast > before * 1.5f && after.kept > 0.995f && after.dirt < 0.005f && after.filled < 0.08f
                if (!good) faults += "$page in $filter: $after"
            }
            Photos.save("read-${page.name.lowercase()}", strip(shown))
        }
        assertEquals(emptyList(), faults)
    }

    /** The same lines from each of [images], one below the other and pixel for pixel. */
    private fun strip(images: List<RasterImage>): RasterImage {
        val width = 1100
        val part = 300
        val out = ByteArray(width * part * images.size * 4)
        images.forEachIndexed { index, image ->
            for (row in 0 until part) {
                val from = ((image.height * 4 / 10 + row) * image.width + image.width / 14) * 4
                image.rgba.copyInto(out, (index * part + row) * width * 4, from, from + width * 4)
            }
        }
        return RasterImage(width, part * images.size, out)
    }
}
