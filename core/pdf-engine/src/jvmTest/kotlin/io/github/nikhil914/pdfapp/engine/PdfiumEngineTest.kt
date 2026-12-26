package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.TextSearcher
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PdfiumEngineTest {
    private val engine = PdfiumEngine()

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.use { it.readBytes() }

    private fun withSample(block: suspend (PdfDocumentHandle) -> Unit) = runBlocking {
        val document = engine.open(resource("sample.pdf"))
        try {
            block(document)
        } finally {
            document.close()
        }
    }

    @Test
    fun readsStructure() = withSample { document ->
        assertEquals("Sample document", document.title)
        assertEquals(4, document.pageCount)
        assertEquals(PdfPageSize(400f, 600f), document.pageSizes[0])
        assertEquals(PdfPageSize(600f, 400f), document.pageSizes[1])
        assertEquals(PdfPageSize(320f, 120f), document.pageSizes[3])
        assertEquals(PageRotation.Clockwise90, document.geometry(1).rotation)
        assertEquals(40f, document.geometry(3).box.left)

        val outline = document.outline()
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4"), outline.map { it.title })
        assertEquals("Section 2.1", outline[1].children.single().title)
        assertEquals(2, outline[2].page)
    }

    @Test
    fun readsLinksAndImages() = withSample { document ->
        val targets = document.links(0).map { it.target }
        assertTrue(LinkTarget.Page(2) in targets)
        assertTrue(LinkTarget.Uri("https://example.com/a") in targets)
        assertTrue(LinkTarget.Uri("https://example.org/b") in targets)
        val image = document.imageBounds(0).single()
        assertEquals(250f, image.left, 0.5f)
        assertEquals(180f, image.top, 0.5f)
    }

    /** The highlight for a word must land on its ink, on plain, rotated and cropped pages. */
    @Test
    fun searchHighlightsLandOnTheDrawnText() = withSample { document ->
        val searcher = TextSearcher.compile(SearchQuery("quick"))!!
        for (page in listOf(0, 1, 3)) {
            val hit = searcher.search(page, document.text(page)).single()
            val geometry = document.geometry(page)
            val scale = 2f
            val width = (geometry.displaySize.width * scale).toInt()
            val height = (geometry.displaySize.height * scale).toInt()
            val image = document.render(page, width, height)
            val rect = CoordinateMapper(geometry, scale).toView(hit.rects.single())
            assertTrue(rect.left >= 0 && rect.right <= width && rect.top >= 0 && rect.bottom <= height, "page $page: $rect")
            val inside = image.ink(rect)
            assertTrue(inside > 0.1, "page $page has $inside ink under the highlight")
            // The gap after the word is blank, so a shifted highlight would show up here.
            val along = if (geometry.rotation.swapsAxes) {
                ViewRect(rect.left, rect.bottom + 1, rect.right, rect.bottom + 5)
            } else {
                ViewRect(rect.right + 1, rect.top, rect.right + 5, rect.bottom)
            }
            assertTrue(image.ink(along) < 0.02, "page $page has ink beside the word")
        }
    }

    @Test
    fun tilesMatchTheFullPage() = withSample { document ->
        val full = document.render(0, 1200, 1800)
        val tile = document.render(0, 1200, 1800, PixelRegion(100, 150, 512, 512))
        var worst = 0
        for (y in 0 until 512) {
            for (x in 0 until 512) {
                for (channel in 0 until 3) {
                    val a = full.rgba[((y + 150) * 1200 + x + 100) * 4 + channel].toInt() and 0xFF
                    val b = tile.rgba[(y * 512 + x) * 4 + channel].toInt() and 0xFF
                    worst = maxOf(worst, abs(a - b))
                }
            }
        }
        assertTrue(worst <= 40, "largest difference is $worst")
    }

    @Test
    fun drawsFormValuesAndColoursInOrder() = withSample { document ->
        val image = document.render(0, 400, 600)
        val field = ViewRect(52f, 332f, 100f, 348f)
        assertTrue(image.ink(field) > 0.02)
        val pixel = (460 * 400 + 300) * 4
        assertEquals(listOf(200, 30, 30, 255), List(4) { image.rgba[pixel + it].toInt() and 0xFF })
    }

    @Test
    fun asksForPasswordsAndRejectsDamage() = runBlocking {
        val encrypted = resource("encrypted.pdf")
        fun reason(block: suspend () -> Unit) = assertFailsWith<PdfOpenException> { runBlocking { block() } }.reason
        assertEquals(PdfOpenException.Reason.PasswordRequired, reason { engine.open(encrypted) })
        assertEquals(PdfOpenException.Reason.WrongPassword, reason { engine.open(encrypted, "nope") })
        assertEquals(PdfOpenException.Reason.Damaged, reason { engine.open("not a pdf".encodeToByteArray()) })
        assertEquals(PdfOpenException.Reason.Damaged, reason { engine.open(ByteArray(0)) })
        val document = engine.open(encrypted, "secret")
        assertTrue("quick" in document.text(0).text)
        document.close()
    }

    /** Used when PDFium's own reason was lost, as happens on Windows. */
    @Test
    fun tellsALockedFileFromADamagedOne() = runBlocking {
        val encrypted = resource("encrypted.pdf")
        assertEquals(PdfOpenException.Reason.PasswordRequired, engine.passwordProblem(encrypted, null)?.reason)
        assertEquals(PdfOpenException.Reason.WrongPassword, engine.passwordProblem(encrypted, "nope")?.reason)
        assertNull(engine.passwordProblem(encrypted, "secret"))
        assertNull(engine.passwordProblem("not a pdf".encodeToByteArray(), null))
    }

    @Test
    fun rebuildsAFileCutOffBeforeItsCrossReferenceTable() = runBlocking {
        val bytes = resource("sample.pdf")
        val table = bytes.toString(Charsets.ISO_8859_1).lastIndexOf("\nxref")
        val document = engine.open(bytes.copyOf(table))
        assertEquals(4, document.pageCount)
        assertTrue(document.repaired)
        assertTrue("quick" in document.text(0).text)
        document.close()
    }

    @Test
    fun manyCallersAndACloseDoNotCrash() = runBlocking {
        val document = engine.open(resource("sample.pdf"))
        List(40) { n -> async { document.render(n % 4, 200, 300, priority = RenderPriority.entries[n % 3]) } }.awaitAll()
        document.close()
        document.close()
        assertFailsWith<PdfClosedException> { document.text(0) }
        Unit
    }

    private fun RasterImage.ink(rect: ViewRect): Double {
        var dark = 0
        var total = 0
        for (y in rect.top.toInt().coerceAtLeast(0) until rect.bottom.toInt().coerceAtMost(height)) {
            for (x in rect.left.toInt().coerceAtLeast(0) until rect.right.toInt().coerceAtMost(width)) {
                total++
                if ((rgba[(y * width + x) * 4].toInt() and 0xFF) < 128) dark++
            }
        }
        return if (total == 0) 0.0 else dark.toDouble() / total
    }
}
