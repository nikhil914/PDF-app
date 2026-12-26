package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PageMarksTest {
    @Test
    fun fillsInTokens() {
        val mark = PageMark.HeaderFooter(
            emptyMap(),
            firstNumber = 3,
            bates = Bates("ACME", "-X", digits = 4, first = 98),
            date = "2026-12-26",
            fileName = "a{page}.pdf",
        )
        assertEquals("5 of 12", MarkText.expand("{page} of {pages}", mark, 2, 10))
        assertEquals("ACME0100-X", MarkText.expand("{bates}", mark, 2, 10))
        assertEquals("2026-12-26 a{page}.pdf {other}", MarkText.expand("{date} {file} {other}", mark, 0, 1))
    }

    @Test
    fun batesNumbersGrowPastTheirDigits() {
        assertEquals("1000", Bates(digits = 3, first = 999).number(1))
    }

    @Test
    fun wrapsAtSpacesAndInsideLongWords() {
        val measure = { text: String -> text.length.toFloat() }
        assertEquals(listOf("one two", "three"), MarkText.wrap("one two three", 8f, measure))
        assertEquals(listOf("abcd", "efgh", "ij k"), MarkText.wrap("abcdefghij k", 4f, measure))
        assertEquals(listOf("a", "", "b"), MarkText.wrap("a\r\n\nb", 8f, measure))
        val lines = MarkText.wrap("\uD83D\uDE00\uD83D\uDE00", 1f, measure)
        assertEquals("\uD83D\uDE00\uD83D\uDE00", lines.joinToString(""))
        assertTrue(lines.none { it.last().isHighSurrogate() })
    }
}
