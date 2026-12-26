package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test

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
    fun table() {
        HardPage.entries.parallelStream().map { page ->
            buildString {
                appendLine("    == $page")
                for (filter in ScanFilter.entries.reversed()) {
                    val clean = page.scanned.filtered(filter)
                    appendLine("    == %-14s %s".format(filter, read(clean, page.print)))
                    if (filter != ScanFilter.Photo) Photos.save("hard-${page.name.lowercase()}-${filter.name.lowercase()}", clean)
                }
            }
        }.toList().forEach(::print)
    }
}
