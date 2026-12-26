package io.github.nikhil914.pdfapp.engine.kite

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
import io.github.yuroyami.kitepdf.PdfAction
import io.github.yuroyami.kitepdf.PdfAnnotation
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfOutline
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.render.KiteMatrix
import io.github.yuroyami.kitepdf.core.render.KiteRasterCanvas
import io.github.yuroyami.kitepdf.core.render.RgbColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The library is not safe for several threads, so [lock] lets one call in at a time. */
internal class KiteDocument(private val document: PdfDocument) : PdfDocumentHandle {
    private val lock = Mutex()
    private var closed = false

    /** Positions of hidden annotations by page. */
    private val hidden = HashMap<Int, Set<Int>>()

    private val geometries = document.pages.map { page ->
        PageGeometry(page.displayBox.toRect(), PageRotation.ofQuarterTurns(page.rotationNormalized / 90))
    }

    init {
        require(geometries.isNotEmpty()) { "no pages" }
    }

    override val pageSizes: List<PdfPageSize> = geometries.map { it.displaySize }

    override val title: String? = document.info.title?.trim()?.ifEmpty { null }

    /** The library mends files without saying so. */
    override val repaired: Boolean = false

    override suspend fun geometry(page: Int): PageGeometry = locked { geometries[page] }

    override suspend fun render(
        page: Int,
        pageWidth: Int,
        pageHeight: Int,
        region: PixelRegion,
        priority: RenderPriority,
    ): RasterImage {
        require(region.width > 0 && region.height > 0) { "empty region" }
        return locked {
            val source = document.pages[page]
            val canvas = KiteRasterCanvas(region.width, region.height)
            canvas.clear(WHITE, 1.0)
            val size = pageSizes[page]
            val toPixels = KiteMatrix.translation(-region.left.toDouble(), -region.top.toDouble())
                .concat(KiteMatrix.scaling(pageWidth / size.width.toDouble(), pageHeight / size.height.toDouble()))
                .concat(source.pageToDeviceBase())
            val left = hidden[page].orEmpty().mapNotNull { source.annotations.getOrNull(it)?.raw }
            source.renderTo(canvas, toPixels) { annotation -> left.none { it === annotation.raw } }
            val pixels = canvas.toRaster().pixels
            val rgba = ByteArray(pixels.size * 4)
            for (index in pixels.indices) {
                val argb = pixels[index]
                rgba[index * 4] = (argb shr 16).toByte()
                rgba[index * 4 + 1] = (argb shr 8).toByte()
                rgba[index * 4 + 2] = argb.toByte()
                rgba[index * 4 + 3] = OPAQUE
            }
            RasterImage(region.width, region.height, rgba)
        }
    }

    override suspend fun text(page: Int, priority: RenderPriority): PageText = locked {
        document.pages[page].structuredText.toPageText()
    }

    override suspend fun links(page: Int): List<PageLink> = locked {
        val source = document.pages[page]
        val links = source.annotations.filter { it.subtype == PdfAnnotation.Subtype.Link && !it.isHidden }.mapNotNull { link ->
            val target = link.uri?.let(LinkTarget::Uri) ?: target(link.action, link.rawDestination)
            target?.let { PageLink(link.rect.normalized().toRect(), it) }
        }
        // Addresses typed as plain text, unless a real link already covers them.
        links + webLinks(source.structuredText.toPageText()).filter { web -> links.none { overlaps(it.rect, web.rect) } }
    }

    private fun target(action: PdfAction?, destination: PdfObject?): LinkTarget? {
        if (action is PdfAction.Uri) return LinkTarget.Uri(action.uri)
        val raw = destination ?: (action as? PdfAction.GoTo)?.destination
        val page = document.resolveDestination(raw)?.pageIndex ?: return null
        return page.takeIf { it in pageSizes.indices }?.let(LinkTarget::Page)
    }

    private fun webLinks(text: PageText): List<PageLink> = WEB_ADDRESS.findAll(text.text).flatMap { match ->
        val address = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\'', '"')
        text.rects(match.range.first until match.range.first + address.length).map { PageLink(it, LinkTarget.Uri(address)) }
    }.toList()

    override suspend fun imageBounds(page: Int): List<PdfRect> = locked {
        val finder = ImageFinder()
        document.pages[page].renderTo(finder, KiteMatrix.IDENTITY)
        finder.found
    }

    override suspend fun outline(): List<OutlineNode> = locked {
        fun convert(items: List<PdfOutline>): List<OutlineNode> = items.map { item ->
            val target = target(item.action, item.rawDestination)
            OutlineNode(item.title.trim(), (target as? LinkTarget.Page)?.index, convert(item.children))
        }
        convert(document.bookmarks)
    }

    override suspend fun hideAnnotations(page: Int, positions: Set<Int>) = locked { hidden[page] = positions }

    override suspend fun close() {
        withContext(NonCancellable) {
            lock.withLock {
                if (!closed) document.close()
                closed = true
            }
        }
    }

    private suspend fun <T> locked(block: () -> T): T = lock.withLock {
        if (closed) throw PdfClosedException()
        withContext(Dispatchers.Default) {
            try {
                block()
            } catch (failure: RuntimeException) {
                // Callers skip a page that cannot be read, whatever went wrong in it.
                throw failure as? IllegalStateException ?: IllegalStateException(failure.message, failure)
            }
        }
    }

    private fun overlaps(a: PdfRect, b: PdfRect) =
        a.left < b.right && b.left < a.right && a.bottom < b.top && b.bottom < a.top

    private companion object {
        const val OPAQUE: Byte = -1
        val WHITE = RgbColor(1.0, 1.0, 1.0)
        val WEB_ADDRESS = Regex("""https?://[^\s<>]+""", RegexOption.IGNORE_CASE)
    }
}

internal fun KiteRectangle.toRect() = PdfRect(left.toFloat(), bottom.toFloat(), right.toFloat(), top.toFloat())
