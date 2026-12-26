package io.github.nikhil914.pdfapp.engine.pdfium

import dev.nucleusframework.pdfium.*
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageLink
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.engine.PdfClosedException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PixelRegion
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.engine.RenderPriority
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Created, used and closed on [PdfiumThread]. */
internal class PdfiumDocument(
    private var document: Long,
    private val data: Long,
    override val repaired: Boolean,
) : PdfDocumentHandle {
    private class Page(val handle: Long) {
        var text = 0L
        var formReady = false
    }

    private val form = FormLayer(document)

    /** Loading a page parses its content, so the last few stay open. Eldest first. */
    private val pages = LinkedHashMap<Int, Page>()

    /** Flags of hidden annotations as the file has them, by page and position. */
    private val hidden = HashMap<Int, Map<Int, Int>>()

    override val pageSizes: List<PdfPageSize> = List(FPDF_GetPageCount(document).coerceAtLeast(0)) { index ->
        PdfiumMemory.withAlloc(2 * FLOAT) { size ->
            if (FPDF_GetPageSizeByIndexF(document, index, size) == 0) {
                FALLBACK_SIZE
            } else {
                PdfPageSize(PdfiumMemory.getFloat(size), PdfiumMemory.getFloat(size + FLOAT))
                    .takeIf { it.width > 0f && it.height > 0f } ?: FALLBACK_SIZE
            }
        }
    }

    override val title: String? = wideText { buffer, length ->
        val tag = PdfiumMemory.allocUtf8("Title")
        FPDF_GetMetaText(document, tag, buffer, length).also { PdfiumMemory.free(tag) }
    }?.trim()?.ifEmpty { null }

    override suspend fun geometry(page: Int): PageGeometry = onPage(page, RenderPriority.Visible) {
        PageGeometry(boundingBox(it.handle, page), PageRotation.ofQuarterTurns(FPDFPage_GetRotation(it.handle)))
    }

    private fun boundingBox(page: Long, index: Int): PdfRect = PdfiumMemory.withAlloc(4 * FLOAT) { rect ->
        if (FPDF_GetPageBoundingBox(page, rect) == 0) {
            val size = pageSizes[index]
            PdfRect(0f, 0f, size.width, size.height)
        } else {
            readRectF(rect)
        }
    }

    override suspend fun render(
        page: Int,
        pageWidth: Int,
        pageHeight: Int,
        region: PixelRegion,
        priority: RenderPriority,
    ): RasterImage {
        require(region.width > 0 && region.height > 0) { "empty region" }
        val size = Math.multiplyExact(Math.multiplyExact(region.width, region.height), BYTES_PER_PIXEL)
        return onPage(page, priority) { loaded ->
            PdfiumMemory.withAlloc(size) { pixels ->
                val stride = region.width * BYTES_PER_PIXEL
                val bitmap = FPDFBitmap_CreateEx(region.width, region.height, FPDFBitmap_BGRA, pixels, stride)
                check(bitmap != 0L) { "PDFium refused a ${region.width}x${region.height} bitmap" }
                try {
                    FPDFBitmap_FillRect(bitmap, 0, 0, region.width, region.height, WHITE)
                    val flags = FPDF_ANNOT or FPDF_REVERSE_BYTE_ORDER
                    FPDF_RenderPageBitmap(
                        bitmap, loaded.handle, -region.left, -region.top, pageWidth, pageHeight, 0, flags,
                    )
                    if (form.handle != 0L) {
                        prepareForm(loaded)
                        FPDF_FFLDraw(
                            form.handle, bitmap, loaded.handle,
                            -region.left, -region.top, pageWidth, pageHeight, 0, flags,
                        )
                    }
                } finally {
                    FPDFBitmap_Destroy(bitmap)
                }
                RasterImage(region.width, region.height, PdfiumMemory.readBytes(pixels, size))
            }
        }
    }

    override suspend fun text(page: Int, priority: RenderPriority): PageText = onPage(page, priority) { loaded ->
        val textPage = textPage(loaded)
        val count = if (textPage == 0L) 0 else FPDFText_CountChars(textPage)
        if (count <= 0) return@onPage PageText.Empty
        val text = StringBuilder(count)
        val boxes = ArrayList<PdfRect?>(count)
        PdfiumMemory.withAlloc(4 * DOUBLE) { out ->
            for (index in 0 until count) {
                val code = FPDFText_GetUnicode(textPage, index)
                val hasBox = FPDFText_GetCharBox(textPage, index, out, out + 8, out + 16, out + 24) != 0
                val box = if (hasBox && code > ' '.code) {
                    PdfRect(
                        left = PdfiumMemory.getDouble(out).toFloat(),
                        bottom = PdfiumMemory.getDouble(out + 16).toFloat(),
                        right = PdfiumMemory.getDouble(out + 8).toFloat(),
                        top = PdfiumMemory.getDouble(out + 24).toFloat(),
                    )
                } else {
                    null
                }
                for (unit in decode(code)) {
                    text.append(unit)
                    boxes += box
                }
            }
        }
        PageText(text.toString(), boxes)
    }

    private fun decode(code: Int): CharArray = when {
        code == 0 || !Character.isValidCodePoint(code) -> REPLACEMENT
        else -> Character.toChars(code)
    }

    override suspend fun links(page: Int): List<PageLink> = onPage(page, RenderPriority.Preview) { loaded ->
        val links = annotationLinks(loaded.handle)
        // Addresses typed as plain text, unless a real link already covers them.
        links + webLinks(textPage(loaded)).filter { web -> links.none { overlaps(it.rect, web.rect) } }
    }

    private fun annotationLinks(page: Long): List<PageLink> = PdfiumMemory.withAlloc(4 * DOUBLE) { scratch ->
        val links = ArrayList<PageLink>()
        val position = scratch
        val link = scratch + 8
        val rect = scratch + 16
        PdfiumMemory.setInt(position, 0)
        while (FPDFLink_Enumerate(page, position, link) != 0) {
            val annotation = PdfiumMemory.getPointer(link)
            if (annotation == 0L || FPDFLink_GetAnnotRect(annotation, rect) == 0) continue
            val action = FPDFLink_GetAction(annotation)
            val destination = FPDFLink_GetDest(document, annotation)
            target(action, destination)?.let { links += PageLink(readRectF(rect), it) }
        }
        links
    }

    private fun target(action: Long, destination: Long): LinkTarget? {
        val type = if (action == 0L) PDFACTION_UNSUPPORTED else FPDFAction_GetType(action).toInt()
        if (type == PDFACTION_URI) return uri(action)?.let(LinkTarget::Uri)
        val resolved = if (destination == 0L && type == PDFACTION_GOTO) FPDFAction_GetDest(document, action) else destination
        if (resolved == 0L) return null
        return FPDFDest_GetDestPageIndex(document, resolved).takeIf { it in pageSizes.indices }?.let(LinkTarget::Page)
    }

    private fun uri(action: Long): String? {
        val length = FPDFAction_GetURIPath(document, action, 0L, 0L)
        if (length !in 2L..MAX_TEXT) return null
        return PdfiumMemory.withAlloc(length.toInt()) { buffer ->
            FPDFAction_GetURIPath(document, action, buffer, length)
            PdfiumMemory.readBytes(buffer, length.toInt() - 1).decodeToString()
        }
    }

    private fun webLinks(textPage: Long): List<PageLink> {
        val handle = if (textPage == 0L) 0L else FPDFLink_LoadWebLinks(textPage)
        if (handle == 0L) return emptyList()
        try {
            return PdfiumMemory.withAlloc(4 * DOUBLE) { out ->
                (0 until FPDFLink_CountWebLinks(handle)).flatMap { index ->
                    val url = webUrl(handle, index) ?: return@flatMap emptyList()
                    (0 until FPDFLink_CountRects(handle, index)).mapNotNull { part ->
                        if (FPDFLink_GetRect(handle, index, part, out, out + 8, out + 16, out + 24) == 0) return@mapNotNull null
                        val rect = PdfRect(
                            left = PdfiumMemory.getDouble(out).toFloat(),
                            bottom = PdfiumMemory.getDouble(out + 24).toFloat(),
                            right = PdfiumMemory.getDouble(out + 16).toFloat(),
                            top = PdfiumMemory.getDouble(out + 8).toFloat(),
                        )
                        PageLink(rect, LinkTarget.Uri(url))
                    }
                }
            }
        } finally {
            FPDFLink_CloseWebLinks(handle)
        }
    }

    private fun webUrl(handle: Long, index: Int): String? {
        val units = FPDFLink_GetURL(handle, index, 0L, 0)
        if (units !in 2..MAX_TEXT.toInt()) return null
        return PdfiumMemory.withAlloc(units * 2) { buffer ->
            val written = FPDFLink_GetURL(handle, index, buffer, units)
            PdfiumMemory.readUtf16(buffer, minOf(written, units)).trimEnd('\u0000').ifEmpty { null }
        }
    }

    override suspend fun imageBounds(page: Int): List<PdfRect> = onPage(page, RenderPriority.Preview) { loaded ->
        PdfiumMemory.withAlloc(4 * FLOAT) { out ->
            (0 until FPDFPage_CountObjects(loaded.handle)).mapNotNull { index ->
                val item = FPDFPage_GetObject(loaded.handle, index)
                if (item == 0L || FPDFPageObj_GetType(item) != FPDF_PAGEOBJ_IMAGE) return@mapNotNull null
                if (FPDFPageObj_GetBounds(item, out, out + 4, out + 8, out + 12) == 0) return@mapNotNull null
                PdfRect(
                    PdfiumMemory.getFloat(out),
                    PdfiumMemory.getFloat(out + 4),
                    PdfiumMemory.getFloat(out + 8),
                    PdfiumMemory.getFloat(out + 12),
                )
            }
        }
    }

    override suspend fun outline(): List<OutlineNode> = onDocument(RenderPriority.Preview) {
        val seen = HashSet<Long>()
        fun level(parent: Long, depth: Int): List<OutlineNode> {
            val nodes = ArrayList<OutlineNode>()
            var bookmark = FPDFBookmark_GetFirstChild(document, parent)
            // A damaged outline can loop back on itself.
            while (bookmark != 0L && depth < MAX_OUTLINE_DEPTH && seen.add(bookmark)) {
                val current = bookmark
                val title = wideText { buffer, length -> FPDFBookmark_GetTitle(current, buffer, length) }.orEmpty()
                val target = target(FPDFBookmark_GetAction(current), FPDFBookmark_GetDest(document, current))
                nodes += OutlineNode(title.trim(), (target as? LinkTarget.Page)?.index, level(current, depth + 1))
                bookmark = FPDFBookmark_GetNextSibling(document, current)
            }
            return nodes
        }
        level(0L, 0)
    }

    override suspend fun hideAnnotations(page: Int, positions: Set<Int>) = onPage<Unit>(page, RenderPriority.Visible) { loaded ->
        val before = hidden[page].orEmpty()
        val flags = HashMap<Int, Int>()
        for (position in before.keys + positions) {
            val annotation = FPDFPage_GetAnnot(loaded.handle, position)
            if (annotation == 0L) continue
            val original = before[position] ?: FPDFAnnot_GetFlags(annotation)
            if (position in positions) flags[position] = original
            FPDFAnnot_SetFlags(annotation, if (position in positions) original or FPDF_ANNOT_FLAG_HIDDEN else original)
            FPDFPage_CloseAnnot(annotation)
        }
        if (flags.isEmpty()) hidden.remove(page) else hidden[page] = flags
    }

    override suspend fun close() {
        withContext(NonCancellable) {
            PdfiumThread.run {
                if (document == 0L) return@run
                pages.values.forEach(::closePage)
                pages.clear()
                form.close()
                FPDF_CloseDocument(document)
                document = 0L
                PdfiumMemory.free(data)
            }
        }
    }

    private suspend fun <T> onDocument(priority: RenderPriority, block: () -> T): T = PdfiumThread.run(priority) {
        if (document == 0L) throw PdfClosedException()
        block()
    }

    private suspend fun <T> onPage(index: Int, priority: RenderPriority, block: (Page) -> T): T {
        require(index in pageSizes.indices) { "page $index of $pageCount" }
        return onDocument(priority) { block(page(index)) }
    }

    private fun page(index: Int): Page {
        pages.remove(index)?.let { page ->
            pages[index] = page
            return page
        }
        val handle = FPDF_LoadPage(document, index)
        check(handle != 0L) { "Page ${index + 1} cannot be read" }
        val page = Page(handle)
        pages[index] = page
        if (pages.size > OPEN_PAGES) {
            val eldest = pages.keys.first()
            pages.remove(eldest)?.let(::closePage)
        }
        return page
    }

    private fun textPage(page: Page): Long {
        if (page.text == 0L) page.text = FPDFText_LoadPage(page.handle)
        return page.text
    }

    private fun prepareForm(page: Page) {
        if (page.formReady) return
        FORM_OnAfterLoadPage(page.handle, form.handle)
        page.formReady = true
    }

    private fun closePage(page: Page) {
        if (page.text != 0L) FPDFText_ClosePage(page.text)
        if (page.formReady) FORM_OnBeforeClosePage(page.handle, form.handle)
        FPDF_ClosePage(page.handle)
    }

    private fun wideText(read: (buffer: Long, length: Long) -> Long): String? {
        val length = read(0L, 0L)
        if (length !in 4L..MAX_TEXT) return null
        return PdfiumMemory.withAlloc(length.toInt()) { buffer ->
            read(buffer, length)
            PdfiumMemory.readUtf16(buffer, length.toInt() / 2 - 1)
        }
    }

    /** An FS_RECTF: left, top, right, bottom. */
    private fun readRectF(rect: Long): PdfRect {
        val left = PdfiumMemory.getFloat(rect)
        val top = PdfiumMemory.getFloat(rect + 4)
        val right = PdfiumMemory.getFloat(rect + 8)
        val bottom = PdfiumMemory.getFloat(rect + 12)
        return PdfRect(minOf(left, right), minOf(top, bottom), maxOf(left, right), maxOf(top, bottom))
    }

    private fun overlaps(a: PdfRect, b: PdfRect) =
        a.left < b.right && b.left < a.right && a.bottom < b.top && b.bottom < a.top

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val FLOAT = 4
        const val DOUBLE = 8
        const val WHITE = 0xFFFFFFFFL
        const val OPEN_PAGES = 8
        const val MAX_OUTLINE_DEPTH = 32
        const val MAX_TEXT = 65_536L
        val FALLBACK_SIZE = PdfPageSize(612f, 792f)
        val REPLACEMENT = charArrayOf('\uFFFD')
    }
}
