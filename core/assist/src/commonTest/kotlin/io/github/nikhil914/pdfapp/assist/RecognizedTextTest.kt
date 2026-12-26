package io.github.nikhil914.pdfapp.assist

import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ViewRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecognizedTextTest {
    private fun word(text: String, left: Float, top: Float, rightToLeft: Boolean = false) =
        RecognizedWord(text, ViewRect(left, top, left + 20f * text.length, top + 40f), 0.9f, rightToLeft)

    private val upright = PageGeometry(PdfRect(0f, 0f, 200f, 300f), PageRotation.None)

    @Test
    fun joinsWordsAndLines() {
        val page = RecognizedPage(
            listOf(
                RecognizedLine(listOf(word("Dear", 20f, 40f), word(" ", 110f, 40f), word("Ana", 120f, 40f))),
                RecognizedLine(emptyList()),
                RecognizedLine(listOf(word("Hi", 20f, 100f))),
            ),
        ).toPageText(upright, pixelsPerPoint = 2f)
        assertEquals("Dear Ana\nHi", page.text)
        assertEquals(PdfRect(10f, 260f, 20f, 280f), page.box(0))
        assertEquals(PdfRect(20f, 260f, 30f, 280f), page.box(1))
        assertNull(page.box(4))
        assertEquals(listOf(PdfRect(10f, 230f, 30f, 250f)), page.rects(9..10))
    }

    @Test
    fun followsTurnedPages() {
        val turned = PageGeometry(PdfRect(0f, 0f, 200f, 300f), PageRotation.Clockwise90)
        val page = RecognizedPage(listOf(RecognizedLine(listOf(word("ab", 20f, 40f))))).toPageText(turned, 2f)
        assertEquals(PdfRect(20f, 10f, 40f, 20f), page.box(0))
        assertEquals(PdfRect(20f, 20f, 40f, 30f), page.box(1))
    }

    @Test
    fun startsRightToLeftWordsAtTheRight() {
        val page = RecognizedPage(listOf(RecognizedLine(listOf(word("אב", 20f, 40f, rightToLeft = true))))).toPageText(upright, 2f)
        assertEquals(PdfRect(20f, 260f, 30f, 280f), page.box(0))
        assertEquals(PdfRect(10f, 260f, 20f, 280f), page.box(1))
    }
}
