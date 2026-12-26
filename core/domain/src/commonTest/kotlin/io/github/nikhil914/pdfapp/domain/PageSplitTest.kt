package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PageSplitTest {
    @Test
    fun readsRanges() {
        assertEquals(listOf(0..2, 4..4, 7..9), PageSplit.parseRanges("1-3, 5; 8-", 10))
        assertEquals(listOf(0..3), PageSplit.parseRanges("-4", 10))
        assertEquals(listOf(8..9, 0..0), PageSplit.parseRanges("9 – 10, 1", 10))
    }

    @Test
    fun rejectsBadRanges() {
        for (text in listOf("", " , ", "0", "11", "3-2", "a", "-", "1-2-3", "99999999999")) {
            assertNull(PageSplit.parseRanges(text, 10), text)
        }
    }

    @Test
    fun splitsByCount() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), PageSplit.every(2, 5).map { it.pages })
        assertEquals("page 5", PageSplit.every(2, 5).last().name)
    }

    @Test
    fun splitsByChapterWithoutLosingPages() {
        val outline = listOf(OutlineNode("Two", 5), OutlineNode("One", 2, listOf(OutlineNode("1.1", 3))), OutlineNode("Web", null))
        val parts = PageSplit.byChapters(outline, 8)
        assertEquals(listOf("Front matter", "One", "Two"), parts.map { it.name })
        assertEquals((0..7).toList(), parts.flatMap { it.pages })
        assertEquals(emptyList(), PageSplit.byChapters(listOf(OutlineNode("Web", null)), 8))
    }

    @Test
    fun makesSafeAndDifferentFileNames() {
        val parts = listOf("a/b", "A:B", "x").map { SplitPart(it, listOf(0)) }
        assertEquals(listOf("Doc - a_b.pdf", "Doc - A_B (2).pdf", "Doc - x.pdf"), PageSplit.fileNames("Doc", parts))
    }
}
