package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageLink
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect

interface PdfEngine {
    /**
     * Opens a document. [bytes] is copied and may be discarded.
     *
     * @throws PdfOpenException when the document cannot be opened
     */
    suspend fun open(bytes: ByteArray, password: String? = null): PdfDocumentHandle
}

/**
 * An open document. Calls are safe from any coroutine and cancel cleanly while still queued. After
 * [close] every call fails with [PdfClosedException].
 */
interface PdfDocumentHandle {
    /** Displayed page sizes in points, rotation applied. */
    val pageSizes: List<PdfPageSize>

    val pageCount: Int get() = pageSizes.size

    val title: String?

    /** The file was damaged and had to be rebuilt, so what is shown may differ from the original. */
    val repaired: Boolean

    suspend fun geometry(page: Int): PageGeometry

    /** Draws [region] of a page that is [pageWidth] by [pageHeight] pixels in full. */
    suspend fun render(
        page: Int,
        pageWidth: Int,
        pageHeight: Int,
        region: PixelRegion = PixelRegion(0, 0, pageWidth, pageHeight),
        priority: RenderPriority = RenderPriority.Visible,
    ): RasterImage

    suspend fun text(page: Int, priority: RenderPriority = RenderPriority.Visible): PageText

    suspend fun links(page: Int): List<PageLink>

    /** Where pictures sit on the page, in page space. */
    suspend fun imageBounds(page: Int): List<PdfRect>

    suspend fun outline(): List<OutlineNode>

    /**
     * Leaves the annotations at [positions] in the page's list out of [render], and shows all
     * others. The document itself does not change.
     */
    suspend fun hideAnnotations(page: Int, positions: Set<Int>)

    /** Frees the document once queued work has finished. Safe to call twice. */
    suspend fun close()
}

enum class RenderPriority { Visible, Preview, Background }

data class PixelRegion(val left: Int, val top: Int, val width: Int, val height: Int)

/** Opaque pixels, four bytes each in R, G, B, A order, rows packed. */
class RasterImage(val width: Int, val height: Int, val rgba: ByteArray)

class PdfOpenException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason { PasswordRequired, WrongPassword, Damaged, Unsupported }
}

class PdfClosedException : IllegalStateException("The document is closed")
