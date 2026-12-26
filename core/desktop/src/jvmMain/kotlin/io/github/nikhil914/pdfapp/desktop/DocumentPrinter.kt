package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.engine.PdfClosedException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PixelRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Window
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import javax.print.attribute.HashPrintRequestAttributeSet
import javax.print.attribute.PrintRequestAttributeSet
import javax.print.attribute.standard.DialogOwner
import javax.print.attribute.standard.DialogTypeSelection
import kotlin.math.ceil
import kotlin.math.sqrt

class PrintFailedException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Prints through the system's own dialog. */
class DocumentPrinter(private val document: PdfDocumentHandle, name: String) {
    private val job = PrinterJob.getPrinterJob().apply { jobName = name }
    private val attributes: PrintRequestAttributeSet = HashPrintRequestAttributeSet()

    /** Asks for a printer, pages and copies. Call on the UI thread. False when cancelled. */
    fun askUser(owner: Window): Boolean {
        if (job.printService == null) throw PrintFailedException("No printer is set up on this computer.")
        attributes.add(DialogTypeSelection.NATIVE)
        attributes.add(DialogOwner(owner))
        job.setPageable(PagesOnPaper(document, fullSheet()) {})
        return job.printDialog(attributes)
    }

    /** Returns once the whole job is with the system. Cancelling the coroutine drops the job. */
    suspend fun print(onPage: (Int) -> Unit) {
        val work = currentCoroutineContext()[Job]
        withContext(Dispatchers.IO) {
            job.setPageable(
                // The dialog may have changed the printer or the paper.
                PagesOnPaper(document, fullSheet()) { page ->
                    if (work?.isActive == false) job.cancel()
                    onPage(page)
                },
            )
            try {
                job.print(attributes)
            } catch (failure: PrinterException) {
                ensureActive()
                throw PrintFailedException("The document could not be printed. ${failure.message.orEmpty()}".trim(), failure)
            }
        }
    }

    /** The chosen paper with the smallest margins the printer allows. */
    private fun fullSheet(): PageFormat {
        val format = job.getPageFormat(attributes)
        format.orientation = PageFormat.PORTRAIT
        format.paper = format.paper.apply { setImageableArea(0.0, 0.0, width, height) }
        return job.validatePage(format)
    }
}

/** Every page on its own sheet, turned to match and never enlarged. */
internal class PagesOnPaper(
    private val document: PdfDocumentHandle,
    private val sheet: PageFormat,
    private val onPage: (Int) -> Unit,
) : Pageable, Printable {
    private var drawn: Pair<Int, BufferedImage>? = null

    override fun getNumberOfPages(): Int = document.pageCount

    override fun getPageFormat(pageIndex: Int): PageFormat {
        val size = document.pageSizes[pageIndex]
        return (sheet.clone() as PageFormat).apply {
            orientation = if (size.width > size.height) PageFormat.LANDSCAPE else PageFormat.PORTRAIT
        }
    }

    override fun getPrintable(pageIndex: Int): Printable = this

    override fun print(graphics: Graphics, format: PageFormat, pageIndex: Int): Int {
        if (pageIndex !in document.pageSizes.indices) return Printable.NO_SUCH_PAGE
        val area = Rectangle2D.Double(format.imageableX, format.imageableY, format.imageableWidth, format.imageableHeight)
        val place = placeOnSheet(document.pageSizes[pageIndex], area)
        val image = image(pageIndex, place)
        val canvas = graphics as Graphics2D
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        val toPaper = AffineTransform(place.width / image.width, 0.0, 0.0, place.height / image.height, place.x, place.y)
        canvas.drawImage(image, toPaper, null)
        return Printable.PAGE_EXISTS
    }

    /** The system asks for the same page several times, so the last one is kept. */
    private fun image(page: Int, place: Rectangle2D): BufferedImage {
        drawn?.let { (index, image) -> if (index == page) return image }
        drawn = null
        onPage(page)
        val density = printDensity(place.width, place.height)
        val width = ceil(place.width * density).toInt().coerceAtLeast(1)
        val height = ceil(place.height * density).toInt().coerceAtLeast(1)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val pixels = (image.raster.dataBuffer as DataBufferInt).data
        for (top in 0 until height step BAND) {
            val band = PixelRegion(0, top, width, minOf(BAND, height - top))
            val rgba = try {
                runBlocking { document.render(page, width, height, band) }.rgba
            } catch (_: PdfClosedException) {
                throw PrinterException("It was closed before every page was sent.")
            }
            for (index in 0 until band.width * band.height) {
                val red = rgba[index * 4].toInt() and 0xFF
                val green = rgba[index * 4 + 1].toInt() and 0xFF
                val blue = rgba[index * 4 + 2].toInt() and 0xFF
                pixels[top * width + index] = (red shl 16) or (green shl 8) or blue
            }
        }
        drawn = page to image
        return image
    }

    private companion object {
        const val BAND = 1024
    }
}

/** Centres a page in the printable [area], shrinking it when it is too large. */
internal fun placeOnSheet(page: PdfPageSize, area: Rectangle2D): Rectangle2D {
    val scale = minOf(1.0, area.width / page.width, area.height / page.height)
    val width = page.width * scale
    val height = page.height * scale
    return Rectangle2D.Double(area.x + (area.width - width) / 2, area.y + (area.height - height) / 2, width, height)
}

/** Pixels per point: 300 dpi, or less on very large sheets so one page always fits in memory. */
internal fun printDensity(width: Double, height: Double): Double =
    minOf(300.0 / 72, sqrt(MAX_PIXELS / (width * height)))

private const val MAX_PIXELS = 40_000_000.0
