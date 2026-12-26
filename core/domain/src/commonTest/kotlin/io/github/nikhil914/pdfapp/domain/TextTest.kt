package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TextTest {
    /** Letters 10 wide and 12 tall, lines 20 apart, first line at y 100. */
    private fun page(vararg lines: String): PageText {
        val text = lines.joinToString("\n")
        var line = 0
        var column = 0
        val boxes = text.map { char ->
            if (char == '\n') {
                line++
                column = 0
                null
            } else {
                val x = column++ * 10f
                val y = 100f - line * 20f
                PdfRect(x, y, x + 10f, y + 12f)
            }
        }
        return PageText(text, boxes)
    }

    private val sample = page("The quick fox", "jumps The FOX")

    private fun find(query: SearchQuery) = assertNotNull(TextSearcher.compile(query)).search(3, sample)

    @Test
    fun searchIgnoresCaseUnlessAsked() {
        assertEquals(2, find(SearchQuery("fox")).size)
        assertEquals(1, find(SearchQuery("FOX", matchCase = true)).size)
    }

    @Test
    fun highlightsCoverTheMatchedCharacters() {
        val hit = find(SearchQuery("quick")).single()
        assertEquals(3, hit.page)
        assertEquals(listOf(PdfRect(40f, 100f, 90f, 112f)), hit.rects)
        assertEquals("quick", hit.snippet.substring(hit.snippetMatch))
    }

    @Test
    fun aPhraseAcrossLinesGetsOneRectanglePerLine() {
        val hit = find(SearchQuery("fox jumps")).single()
        assertEquals(listOf(PdfRect(100f, 100f, 130f, 112f), PdfRect(0f, 80f, 50f, 92f)), hit.rects)
        assertEquals("fox jumps", hit.snippet.substring(hit.snippetMatch))
    }

    @Test
    fun wholeWordAndRegex() {
        assertEquals(0, find(SearchQuery("jump", wholeWord = true)).size)
        assertEquals(2, find(SearchQuery("f.x", regex = true)).size)
        assertEquals(0, find(SearchQuery("f.x")).size)
        assertNull(TextSearcher.compile(SearchQuery("(", regex = true)))
        assertNull(TextSearcher.compile(SearchQuery("  ")))
    }

    @Test
    fun findsTheCharacterUnderOrNearAPoint() {
        assertEquals(4, sample.indexAt(PdfPoint(45f, 105f)))
        assertEquals(-1, sample.indexAt(PdfPoint(500f, 105f), tolerance = 20f))
        assertEquals(12, sample.indexAt(PdfPoint(140f, 105f), tolerance = 20f))
        assertEquals(4..8, sample.wordAt(6))
    }

    @Test
    fun selectionSpansPagesInEitherDirection() {
        val selection = TextSelection(TextPosition(2, 4), TextPosition(0, 7))
        assertEquals(7..9, selection.rangeOn(0, 10))
        assertEquals(0..9, selection.rangeOn(1, 10))
        assertEquals(0..4, selection.rangeOn(2, 10))
        assertNull(selection.rangeOn(3, 10))
    }
}
