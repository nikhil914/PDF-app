package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScrollLinkTest {
    private fun viewport(pages: Int, options: LayoutOptions = LayoutOptions(), width: Float = 500f, height: Float = 800f) =
        Viewport(List(pages) { PdfPageSize(600f, height) }, 0, options).apply { resize(Size(width, 700f), 1f) }

    @Test
    fun aPlaceIsTheSameInEveryLayout() {
        for (mode in LayoutMode.entries) for (rightToLeft in listOf(false, true)) {
            val viewport = viewport(12, LayoutOptions(mode, rightToLeft = rightToLeft))
            viewport.zoomTo(2f)
            for (along in listOf(0f, 3.25f, 7f, 8.5f)) {
                viewport.goTo(ReadingPlace(along, 0.5f))
                val place = viewport.place
                assertEquals(along, place.along, 0.01f, "$mode, right to left: $rightToLeft")
                assertEquals(0.5f, place.across, 0.01f)
            }
        }
    }

    @Test
    fun placesGrowEvenlyAcrossTheGapsBetweenPages() {
        val viewport = viewport(5)
        var last = viewport.place.along
        repeat(200) {
            viewport.scrollBy(Offset(0f, 7f))
            val next = viewport.place.along
            assertTrue(next - last < 0.02f, "jumped from $last to $next")
            last = next
        }
        assertTrue(last > 1f)
    }

    @Test
    fun bothScrollAndStayAsFarApart() {
        val first = viewport(20)
        val second = viewport(20, width = 900f, height = 500f)
        second.goTo(3)
        val before = second.place.along - first.place.along
        val link = ScrollLink(first, second)
        repeat(30) {
            first.scrollBy(Offset(0f, 90f))
            link.follow()
        }
        assertTrue(first.place.along > 2f)
        assertEquals(before, second.place.along - first.place.along, 0.01f)
        second.goTo(12)
        link.follow()
        assertEquals(second.place.along - before, first.place.along, 0.01f)
    }

    @Test
    fun turnedPagesTurnOnTheOtherSideToo() {
        val single = LayoutOptions(LayoutMode.SinglePage)
        // The low pages stand in the middle of the screen with room above them.
        for (height in listOf(800f, 200f)) for (follower in listOf(single, LayoutOptions())) {
            val first = viewport(20, single, height = height)
            val second = viewport(20, follower, height = height)
            val link = ScrollLink(first, second)
            for (page in 1..5) {
                first.nextPage()
                link.follow()
                assertEquals(page, first.currentPage)
                assertEquals(page.toFloat(), second.place.along, 0.01f, "$follower, $height high")
            }
            first.previousPage()
            link.follow()
            assertEquals(4f, second.place.along, 0.01f)
        }
    }

    @Test
    fun theLongerDocumentGoesOnWithoutTheOther() {
        val long = viewport(20)
        val short = viewport(3)
        val link = ScrollLink(long, short)
        long.goTo(10)
        link.follow()
        val end = short.place
        long.goTo(15)
        link.follow()
        assertEquals(end, short.place)
        long.goTo(1)
        link.follow()
        assertEquals(long.place.along, short.place.along, 0.01f)

        // Scrolling the short one from its end moves the long one on from where it is.
        long.goTo(10)
        link.follow()
        val at = long.place.along
        short.scrollBy(Offset(0f, -60f))
        link.follow()
        assertTrue(long.place.along in at - 0.2f..at, "jumped from $at to ${long.place.along}")
    }

    @Test
    fun zoomStaysWithEachSide() {
        val first = viewport(10)
        val second = viewport(10)
        val link = ScrollLink(first, second)
        val zoom = second.zoom
        first.zoomTo(3f)
        link.follow()
        assertEquals(zoom, second.zoom)
        assertEquals(first.place.along, second.place.along, 0.01f)
    }

    @Test
    fun theDocumentIsFreedWithTheLastSession() = runBlocking(Dispatchers.Unconfined) {
        val document = FakeDocument(List(5) { "text" })
        val first = ReaderSession(document, this, "A.pdf")
        first.viewport.resize(Size(500f, 700f), 1f)
        first.viewport.goTo(3)
        val second = first.secondView()
        assertEquals(3, second.viewport.currentPage)
        first.close()
        assertEquals(0, document.closed)
        second.close()
        assertEquals(1, document.closed)
    }
}
