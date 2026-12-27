package io.github.nikhil914.pdfapp.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineFinderTest {
    private val width = 320
    private val height = 160

    /** A map in which a bar of the given size stands out. */
    private fun FloatArray.bar(centerX: Float, centerY: Float, length: Float, thickness: Float, degrees: Float = 0f, chance: Float = 0.9f) = apply {
        val angle = (degrees / 180 * PI).toFloat()
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x + 0.5f - centerX
            val dy = y + 0.5f - centerY
            val along = dx * cos(angle) + dy * sin(angle)
            val across = dy * cos(angle) - dx * sin(angle)
            if (abs(along) <= length / 2 && abs(across) <= thickness / 2) this[y * width + x] = chance
        }
    }

    private fun map() = FloatArray(width * height)

    @Test
    fun findsEachLineWithItsMargin() {
        val lines = linesIn(map().bar(100f, 40f, 160f, 10f).bar(100f, 90f, 100f, 10f), width, height).sortedBy { it.centerY }
        assertEquals(2, lines.size)
        assertEquals(LineBox(100f, 40f, 160f, 10f, 0f).centerX, lines[0].centerX, 0.01f)
        val margin = 160f * 10 * 1.6f / (2 * 170)
        assertEquals(160 + 2 * margin, lines[0].length, 0.01f)
        assertEquals(10 + 2 * margin, lines[0].height, 0.01f)
        assertEquals(90f, lines[1].centerY, 0.01f)
    }

    @Test
    fun followsTiltedLines() {
        for (degrees in listOf(-20f, -3f, 7f, 30f)) {
            val line = linesIn(map().bar(160f, 80f, 180f, 12f, degrees), width, height).single()
            assertEquals(degrees, (line.angle * 180 / PI).toFloat(), 1.5f)
            assertEquals(160f, line.centerX, 1f)
            assertTrue(line.length > 6 * line.height, "$line")
        }
    }

    @Test
    fun ignoresSpecksAndDoubtfulPatches() {
        val chances = map().bar(50f, 50f, 2f, 2f).bar(200f, 100f, 80f, 10f, chance = 0.4f)
        assertEquals(emptyList(), linesIn(chances, width, height))
    }
}
