package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.ViewRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewportTest {
    private fun viewport(pages: Int = 10, page: Int = 0, options: LayoutOptions = LayoutOptions()) =
        Viewport(List(pages) { PdfPageSize(600f, 800f) }, page, options).apply { resize(Size(1000f, 700f), 1f) }

    /** Where in the page, as a fraction, the point under [anchor] lies. */
    private fun Viewport.under(anchor: Offset, page: Int): Offset {
        val rect = layout.placement(page)!!.rect
        return Offset((offset.x + anchor.x - rect.left) / rect.width, (offset.y + anchor.y - rect.top) / rect.height)
    }

    @Test
    fun zoomKeepsThePointUnderThePointer() {
        val viewport = viewport()
        viewport.goTo(4)
        viewport.scrollBy(Offset(0f, 200f))
        val anchor = Offset(400f, 300f)
        val before = viewport.under(anchor, 4)
        for (zoom in listOf(3f, 8f, 2f)) {
            viewport.zoomTo(zoom, anchor)
            val after = viewport.under(anchor, 4)
            assertEquals(before.x, after.x, 0.001f, "x at $zoom")
            assertEquals(before.y, after.y, 0.001f, "y at $zoom")
        }
    }

    @Test
    fun zoomStaysWithinItsLimits() {
        val viewport = viewport()
        viewport.zoomTo(100f)
        assertEquals(8f, viewport.zoom)
        viewport.zoomTo(0.001f)
        assertEquals(0.25f, viewport.zoom)
    }

    @Test
    fun largeSheetsStillFitTheWidth() {
        val viewport = Viewport(listOf(PdfPageSize(3400f, 2400f)), 0, LayoutOptions()).apply { resize(Size(400f, 700f), 1f) }
        val fitted = viewport.zoom
        assertTrue(viewport.layout.width <= 400.5f)
        viewport.zoomOut()
        assertEquals(fitted, viewport.zoom)
    }

    @Test
    fun opensOnTheSavedPage() = assertEquals(6, viewport(page = 6).currentPage)

    @Test
    fun resizingKeepsThePage() {
        val viewport = viewport()
        viewport.goTo(5)
        viewport.resize(Size(500f, 900f), 1f)
        assertEquals(5, viewport.currentPage)
    }

    @Test
    fun changingTheLayoutKeepsThePage() {
        val viewport = viewport()
        viewport.goTo(5)
        for (mode in listOf(LayoutMode.SinglePage, LayoutMode.Horizontal, LayoutMode.Continuous)) {
            viewport.changeLayout(LayoutOptions(mode))
            assertEquals(5, viewport.currentPage, "$mode")
        }
        viewport.changeLayout(LayoutOptions(LayoutMode.Spread))
        assertTrue(viewport.currentPage in 5..6)
    }

    @Test
    fun pagesTurnBySpread() {
        val viewport = viewport(options = LayoutOptions(LayoutMode.Spread, coverAlone = true))
        viewport.nextPage()
        assertEquals(1, viewport.currentPage)
        viewport.nextPage()
        assertEquals(3, viewport.currentPage)
        viewport.previousPage()
        assertEquals(1, viewport.currentPage)
    }

    @Test
    fun scrollStopsAtTheEnds() {
        val viewport = viewport(pages = 1)
        assertEquals(Offset.Zero, viewport.scrollBy(Offset(0f, -50f)))
        viewport.scrollBy(Offset(0f, 100_000f))
        assertEquals(viewport.layout.height, viewport.visibleRect.bottom, 0.5f)
    }

    @Test
    fun revealMovesOnlyWhenNeeded() {
        val viewport = viewport()
        viewport.goTo(2)
        val before = viewport.offset
        viewport.reveal(2, ViewRect(100f, 100f, 200f, 120f))
        assertEquals(before, viewport.offset)
        viewport.reveal(7, ViewRect(100f, 100f, 200f, 120f))
        assertEquals(7, viewport.currentPage)
    }

    @Test
    fun pagesStayClearOfBarsOverTheCanvas() {
        val viewport = viewport()
        val top = viewport.layout.placement(0)!!.rect.top - viewport.offset.y
        viewport.cover(60f, 80f)
        assertEquals(top + 60f, viewport.layout.placement(0)!!.rect.top - viewport.offset.y, 0.5f)
        assertEquals(0f, viewport.progress, 0.001f)

        viewport.goTo(9)
        viewport.scrollBy(Offset(0f, 100_000f))
        val end = viewport.layout.placement(9)!!.rect.bottom - viewport.offset.y
        assertTrue(end <= 700f - 80f, "the last page ends under the bar, at $end")
        assertEquals(1f, viewport.progress, 0.001f)

        viewport.goTo(4)
        val before = viewport.under(Offset(500f, 300f), 4)
        viewport.cover(60f, 0f)
        assertEquals(before.y, viewport.under(Offset(500f, 300f), 4).y, 0.001f)
    }

    @Test
    fun aWholePageFitsBetweenTheBars() {
        val viewport = viewport(page = 3).apply { fitTo(FitMode.Page) }
        viewport.cover(60f, 80f)
        val page = viewport.layout.placement(3)!!.rect
        assertTrue(page.top - viewport.offset.y >= 60f && page.bottom - viewport.offset.y <= 620f)
    }
}
