package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Paper
import java.awt.print.Printable
import java.io.ByteArrayOutputStream
import java.io.File
import javax.print.DocFlavor
import javax.print.SimpleDoc
import javax.print.StreamPrintServiceFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DocumentPrinterTest {
    private val sample = File("../pdf-engine/src/jvmTest/resources/sample.pdf").readBytes()

    private fun withSample(block: (PdfDocumentHandle) -> Unit) = runBlocking {
        val document = PdfiumEngine().open(sample)
        try {
            block(document)
        } finally {
            document.close()
        }
    }

    private fun a4() = PageFormat().apply {
        paper = Paper().apply {
            setSize(595.0, 842.0)
            setImageableArea(18.0, 18.0, 559.0, 806.0)
        }
    }

    @Test
    fun shrinksLargePagesAndCentresSmallOnes() {
        val area = Rectangle2D.Double(10.0, 20.0, 500.0, 700.0)
        assertEquals(Rectangle2D.Double(10.0, 120.0, 500.0, 500.0), placeOnSheet(PdfPageSize(1000f, 1000f), area))
        assertEquals(Rectangle2D.Double(210.0, 320.0, 100.0, 100.0), placeOnSheet(PdfPageSize(100f, 100f), area))
    }

    @Test
    fun keepsHugeSheetsWithinMemory() {
        assertEquals(300.0 / 72, printDensity(595.0, 842.0))
        val density = printDensity(14_400.0, 14_400.0)
        assertTrue(14_400 * density * 14_400 * density <= 40_000_001)
    }

    @Test
    fun turnsTheSheetForWidePages() = withSample { document ->
        val pages = PagesOnPaper(document, a4()) {}
        for ((index, size) in document.pageSizes.withIndex()) {
            val expected = if (size.width > size.height) PageFormat.LANDSCAPE else PageFormat.PORTRAIT
            assertEquals(expected, pages.getPageFormat(index).orientation)
        }
    }

    @Test
    fun drawsInsideThePrintableArea() = withSample { document ->
        val asked = ArrayList<Int>()
        val pages = PagesOnPaper(document, a4()) { asked += it }
        val format = pages.getPageFormat(0)
        val image = BufferedImage(format.width.toInt(), format.height.toInt(), BufferedImage.TYPE_INT_RGB)
        val canvas = image.createGraphics()
        canvas.color = Color.GREEN
        canvas.fillRect(0, 0, image.width, image.height)
        repeat(2) { assertEquals(Printable.PAGE_EXISTS, pages.print(canvas, format, 0)) }
        assertEquals(listOf(0), asked, "the page was drawn again")
        fun color(x: Int, y: Int) = image.getRGB(x, y) and 0xFFFFFF
        // The page is 400 by 600, so it sits in the middle of the sheet at full size.
        val page = (99..495).flatMap { x -> (123..719).map { y -> color(x, y) } }
        assertEquals(0, page.count { it == 0x00FF00 }, "the page does not reach its edges")
        assertTrue(page.count { it == 0xFFFFFF } > page.size / 2, "no paper")
        assertTrue(page.any { it and 0xFF < 100 && it shr 16 < 100 && it shr 8 and 0xFF < 100 }, "no ink")
        assertEquals(List(4) { 0x00FF00 }, listOf(color(95, 400), color(500, 400), color(300, 119), color(300, 724)))
        assertEquals(Printable.NO_SUCH_PAGE, pages.print(canvas, format, document.pageCount))
    }

    @Test
    fun sendsEveryPageToThePrinter() = withSample { document ->
        val flavor = DocFlavor.SERVICE_FORMATTED.PAGEABLE
        val output = ByteArrayOutputStream()
        val service = StreamPrintServiceFactory.lookupStreamPrintServiceFactories(flavor, "application/postscript")
            .first().getPrintService(output)
        service.createPrintJob().print(SimpleDoc(PagesOnPaper(document, a4()) {}, flavor, null), null)
        val postScript = output.toString(Charsets.ISO_8859_1)
        assertEquals(document.pageCount, Regex("^%%Page:", RegexOption.MULTILINE).findAll(postScript).count())
    }
}
