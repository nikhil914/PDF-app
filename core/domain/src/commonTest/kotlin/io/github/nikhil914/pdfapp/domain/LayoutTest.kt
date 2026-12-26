package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutTest {
    private val sizes = List(5) { PdfPageSize(100f, 200f) }

    private fun layout(options: LayoutOptions, current: Int = 0) =
        layoutPages(sizes, options, scale = 1f, gap = 10f, viewportWidth = 400f, viewportHeight = 300f, currentPage = current)

    @Test
    fun continuousStacksCentredPages() {
        val layout = layout(LayoutOptions())
        assertEquals(ViewRect(150f, 10f, 250f, 210f), layout.placement(0)?.rect)
        assertEquals(220f, layout.placement(1)?.rect?.top)
        assertEquals(5 * 210f + 10f, layout.height)
        assertEquals(1, layout.dominantPage(ViewRect(0f, 200f, 400f, 500f)))
    }

    @Test
    fun spreadPutsTheCoverOnTheRightAndMirrorsForRightToLeft() {
        val book = layout(LayoutOptions(LayoutMode.Spread))
        assertEquals(200f, book.placement(0)?.rect?.left)
        assertEquals(100f, book.placement(1)?.rect?.left)
        assertEquals(200f, book.placement(2)?.rect?.left)
        val manga = layout(LayoutOptions(LayoutMode.Spread, rightToLeft = true))
        assertEquals(100f, manga.placement(0)?.rect?.left)
        assertEquals(200f, manga.placement(1)?.rect?.left)
        assertEquals(100f, manga.placement(2)?.rect?.left)
    }

    @Test
    fun spreadsWithoutACoverPairFromTheFirstPage() {
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4)),
            spreads(5, LayoutOptions(LayoutMode.Spread, coverAlone = false)),
        )
    }

    @Test
    fun horizontalRunsBothWays() {
        assertTrue(layout(LayoutOptions(LayoutMode.Horizontal)).run { placement(0)!!.rect.left < placement(4)!!.rect.left })
        val rtl = layout(LayoutOptions(LayoutMode.Horizontal, rightToLeft = true))
        assertTrue(rtl.placement(0)!!.rect.left > rtl.placement(4)!!.rect.left)
    }

    @Test
    fun singlePageShowsOnlyTheCurrentPage() {
        val layout = layout(LayoutOptions(LayoutMode.SinglePage), current = 3)
        assertEquals(listOf(3), layout.placements.map { it.page })
        assertEquals(50f, layout.placement(3)?.rect?.top)
    }

    @Test
    fun tilesCoverOnlyWhatIsVisible() {
        val tiles = tilesFor(0, 1200, 1700, ViewRect(-50f, 500f, 600f, 1100f))
        assertEquals(setOf(0, 1), tiles.map { it.column }.toSet())
        assertEquals(setOf(0, 1, 2), tiles.map { it.row }.toSet())
        assertEquals(1200 - 1024, TileKey(0, 1200, 1700, 2, 0).width)
        assertTrue(tilesFor(0, 1200, 1700, ViewRect(1300f, 0f, 1400f, 100f)).isEmpty())
    }

    @Test
    fun theCacheStaysWithinItsBudget() {
        val cache = ByteLruCache<Int, Int>(100) { it.toLong() }
        cache[1] = 40
        cache[2] = 40
        cache[1]
        cache[3] = 40
        assertNull(cache[2])
        assertEquals(40, cache[1])
        assertEquals(80, cache.bytes)
        cache[4] = 500
        assertNull(cache[4])
        cache[1] = 10
        assertEquals(50, cache.bytes)
    }
}
