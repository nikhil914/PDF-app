package io.github.nikhil914.pdfapp.reader

import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageLink
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PixelRegion
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.engine.RenderPriority

/** Each page holds the given text on one line, ten points per character. */
internal class FakeDocument(private val pages: List<String>, private val broken: Set<Int> = emptySet()) : PdfDocumentHandle {
    override val pageSizes = pages.map { PdfPageSize(600f, 800f) }
    override val title: String? = null
    override val repaired = false

    override suspend fun geometry(page: Int) = PageGeometry(PdfRect(0f, 0f, 600f, 800f), PageRotation.ofQuarterTurns(0))

    override suspend fun render(page: Int, pageWidth: Int, pageHeight: Int, region: PixelRegion, priority: RenderPriority) =
        RasterImage(region.width, region.height, ByteArray(region.width * region.height * 4))

    override suspend fun text(page: Int, priority: RenderPriority): PageText {
        check(page !in broken) { "unreadable" }
        val text = pages[page]
        return PageText(text, text.indices.map { PdfRect(it * 10f, 700f, it * 10f + 10f, 712f) })
    }

    override suspend fun links(page: Int): List<PageLink> = emptyList()

    override suspend fun imageBounds(page: Int): List<PdfRect> = emptyList()

    override suspend fun outline(): List<OutlineNode> = emptyList()

    override suspend fun hideAnnotations(page: Int, positions: Set<Int>) = Unit

    var closed = 0
        private set

    override suspend fun close() {
        closed++
    }
}
