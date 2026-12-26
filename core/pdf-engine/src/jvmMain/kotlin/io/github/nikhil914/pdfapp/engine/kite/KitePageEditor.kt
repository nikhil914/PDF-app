package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.engine.Compression
import io.github.nikhil914.pdfapp.engine.EditInfo
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEditException.Reason
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.engine.PdfSource
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfOutline
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class KitePageEditor : PdfPageEditor {
    override suspend fun inspect(document: PdfSource): EditInfo = edit {
        val file = document.openForEditing()
        EditInfo(
            pageSizes = file.pages.map { it.geometry.displaySize },
            outline = file.bookmarks.map { it.toNode(file) },
            signed = file.signatures.isNotEmpty(),
            mayArrange = file.mayArrange,
            mayModify = file.permissions.canModifyContents,
        )
    }

    override suspend fun arrange(document: PdfSource?, plan: PagePlan, others: Map<SourceId, PdfSource>): ByteArray = edit {
        require(plan.pages.isNotEmpty()) { "a document needs a page" }
        val base = document?.openForEditing()
        if (base != null && !base.mayArrange) throw PdfEditException(Reason.NotAllowed)
        val used = plan.pages.map { it.origin }
        val files = used.filterIsInstance<PageOrigin.FromFile>().map { it.source }.filter { it != SourceId.Open }.distinct()
            .associateWith { source ->
                others.getValue(source).openForEditing().also {
                    if (!it.permissions.canCopyContents) throw PdfEditException(Reason.NotAllowed)
                }
            }
        val pictures = used.filterIsInstance<PageOrigin.Picture>().associate { it.source to others.getValue(it.source).bytes }
        PageArranger(base ?: emptyDocument(), base != null, files, pictures).write(plan)
    }

    override suspend fun addMark(document: PdfSource, pages: Set<Int>, mark: PageMark): ByteArray = edit {
        require(pages.isNotEmpty()) { "no pages to mark" }
        val file = document.openForModifying()
        PageMarker(file).add(pages.sorted().map(file.pages::get), mark)
    }

    override suspend fun marks(document: PdfSource): List<PlacedMark> = edit {
        val file = document.openForEditing()
        PageMarker(file).list()
    }

    override suspend fun removeMarks(document: PdfSource, ids: Set<String>): ByteArray = edit {
        PageMarker(document.openForModifying()).remove(ids)
    }

    override suspend fun compress(document: PdfSource, level: Compression): ByteArray = edit {
        val packed = Compressor(document.openForModifying(), level).write()
        if (packed.size < document.bytes.size) packed else document.bytes
    }

    override suspend fun imageSize(bytes: ByteArray): PdfPageSize? = edit { pictureSize(bytes) }

    private val PdfDocument.mayArrange: Boolean get() = permissions.canAssembleDocument || permissions.canModifyContents

    private fun PdfSource.openForModifying(): PdfDocument =
        openForEditing().also { if (!it.permissions.canModifyContents) throw PdfEditException(Reason.NotAllowed) }

    private fun emptyDocument() = PdfDocument.open(PdfBuilder().page { }.build())

    private fun PdfOutline.toNode(file: PdfDocument): OutlineNode {
        val page = rawDestination?.let { runCatching { file.resolveDestination(it) }.getOrNull() }?.pageIndex
        return OutlineNode(title, page, children.map { it.toNode(file) })
    }

    /** KitePDF reports broken files with several kinds of exception, some only once a part is read. */
    private suspend fun <T> edit(block: () -> T): T = withContext(Dispatchers.Default) {
        try {
            block()
        } catch (failure: PdfEditException) {
            throw failure
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RuntimeException) {
            throw PdfEditException(Reason.Damaged, failure.message.orEmpty(), failure)
        }
    }
}
