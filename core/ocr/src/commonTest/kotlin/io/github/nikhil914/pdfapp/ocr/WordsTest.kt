package io.github.nikhil914.pdfapp.ocr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordsTest {
    private fun letters(text: String) = text.mapIndexed { index, letter -> Letter(letter.toString(), (index + 0.5f) / text.length, 0.9f) }

    @Test
    fun splitsAtSpaces() {
        val words = wordsOf(letters("to the  sea"))
        assertEquals(listOf("to", "the", "sea"), words.map { it.text })
        assertEquals(0f, words.first().start)
        assertEquals(1f, words.last().end)
        words.zipWithNext { a, b -> assertTrue(a.end < b.start) }
        // "the" fills the letters 3 to 5 of 11.
        assertTrue(words[1].start in 2.5f / 11..3f / 11 && words[1].end in 6f / 11..6.5f / 11)
    }

    @Test
    fun aLoneLetterFillsItsLine() {
        val word = wordsOf(letters("7")).single()
        assertEquals(0f to 1f, word.start to word.end)
        assertEquals(emptyList(), wordsOf(letters("  ")))
    }
}
