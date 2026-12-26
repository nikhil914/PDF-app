package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AnswerPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PartsTest {
    private fun read(vararg pieces: String): List<AnswerPart> {
        val reader = SourceReader((0..19).toSet())
        return pieces.flatMap(reader::read) + reader.finish()
    }

    @Test
    fun readsMarksHoweverTheyAreCut() {
        val answer = "Yes [p. 3, 5] and [pages 7-8], not [1] or [p. 99]. a[0"
        val expected = read(answer)
        assertEquals(listOf(2, 4, 6, 7), expected.filterIsInstance<AnswerPart.Source>().map { it.page })
        assertEquals("Yes [p. 3][p. 5] and [p. 7][p. 8], not [1] or . a[0", expected.asWritten())
        for (cut in 1 until answer.length) assertEquals(expected.asWritten(), read(answer.take(cut), answer.drop(cut)).asWritten())
        assertEquals(expected.asWritten(), read(*answer.map(Char::toString).toTypedArray()).asWritten())
    }

    @Test
    fun doesNotHoldTextBackForLong() {
        val reader = SourceReader(setOf(0))
        assertTrue(reader.read("[" + "x".repeat(80)).isNotEmpty())
    }

    @Test
    fun splitsWithoutLosingText() {
        val text = "Wörter und Zeilen\n".repeat(200) + "x".repeat(500) + "😀".repeat(300)
        val pieces = split(4, text, 100)
        assertEquals(text, pieces.joinToString("") { it.text })
        assertTrue(pieces.all { it.tokens <= 100 && it.page == 4 })
        assertTrue(pieces.none { it.text.first().isLowSurrogate() })
    }

    @Test
    fun findsPagesInScriptsWithoutSpaces() {
        val pages = listOf("天気は晴れでした", "灯台の名前は青い塔です", "食事は魚でした").mapIndexed { page, text -> Passage(page, text) }
        assertEquals(listOf(1), pick(pages, "灯台の名前は？", null, 25).map { it.page })
    }
}
