package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.geometry.Offset
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Everything belonging to one open tab. It outlives the screen, so switching tabs keeps its place. */
class ReaderSession private constructor(
    private val document: PdfDocumentHandle,
    private val users: Users,
    private val parent: CoroutineScope,
    name: String,
    initialPage: Int,
    layout: LayoutOptions,
    readingMode: ReadingMode,
    bookmarks: List<Int>,
    private val cacheBytes: Long,
) {
    constructor(
        document: PdfDocumentHandle,
        parent: CoroutineScope,
        name: String,
        initialPage: Int = 0,
        layout: LayoutOptions = LayoutOptions(),
        readingMode: ReadingMode = ReadingMode.Light,
        bookmarks: List<Int> = emptyList(),
        cacheBytes: Long = 256L shl 20,
    ) : this(document, Users(), parent, name, initialPage, layout, readingMode, bookmarks, cacheBytes)

    /** How many sessions read the same document. */
    private class Users(var count: Int = 0)

    private val job = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)

    val store = ReaderStore(document, scope, name, initialPage, layout, readingMode, bookmarks)
    val viewport = Viewport(document.pageSizes, store.state.value.currentPage, layout)
    val images = PageImages(document, scope, cacheBytes)

    init {
        users.count++
    }

    /** Another place in the same document, which opens at [page] and looks like [model]. */
    fun secondView(model: ReaderSession = this, page: Int = model.viewport.currentPage): ReaderSession {
        val state = model.store.state.value
        val bookmarks = store.state.value.bookmarks
        return ReaderSession(document, users, parent, state.title, page, state.layout, state.readingMode, bookmarks, cacheBytes)
            .also { it.viewport.continueFrom(model.viewport, page) }
    }

    /**
     * Takes over the place, zoom, panel and search of [previous], a version of the same document,
     * and draws what will be on screen so that swapping the two does not flash.
     */
    suspend fun continueFrom(previous: ReaderSession, page: Int) {
        val state = previous.store.state.value
        viewport.changeLayout(state.layout)
        viewport.continueFrom(previous.viewport, page)
        store.dispatch(ReaderAction.ShowSidebar(state.sidebar))
        if (state.search.query.text.isNotEmpty()) store.dispatch(ReaderAction.Search(state.search.query, reveal = false))
        val (tiles, pages) = wanted(viewport)
        store.dispatch(ReaderAction.NeedContent(pages))
        images.show(tiles, pages)
        withTimeoutOrNull(WARM_UP) {
            images.awaitTiles()
            // Tools laid over a page go away while its content is missing, and a text field would lose the focus.
            store.state.first { it.content.keys.containsAll(pages) }
        }
    }

    /** The page at or nearest to [position], in canvas pixels; null until its content has loaded. */
    fun hitTest(position: Offset): PageHit? = hitTest(viewport, store.state.value, position)

    /** Pages on screen whose content has loaded, in page order. Reading this while drawing follows every scroll. */
    fun visiblePages(state: ReaderState = store.state.value): List<VisiblePage> =
        viewport.layout.visible(viewport.visibleRect).sortedBy { it.page }.mapNotNull { placement ->
            val content = state.content[placement.page] ?: return@mapNotNull null
            VisiblePage(
                placement.page,
                content,
                CoordinateMapper(content.geometry, placement.rect.width / content.geometry.displaySize.width),
                Offset(placement.rect.left, placement.rect.top) - viewport.offset,
            )
        }

    private var hidden = emptyMap<Int, Set<Int>>()

    /** Leaves these stored annotations out of the pages, given by page and position, and shows all others. */
    suspend fun hideAnnotations(positions: Map<Int, Set<Int>>) {
        val changed = (hidden.keys + positions.keys).filterTo(HashSet()) { hidden[it].orEmpty() != positions[it].orEmpty() }
        if (changed.isEmpty()) return
        hidden = positions
        for (page in changed) document.hideAnnotations(page, positions[page].orEmpty())
        images.refresh(changed)
    }

    /** Stops all work on the document. The last session to close frees it. */
    suspend fun close() {
        job.cancelAndJoin()
        if (--users.count == 0) document.close()
    }

    private companion object {
        const val WARM_UP = 500L
    }
}

/** A page on screen. [mapper] gives positions from the page's corner, which is at [corner] on the canvas. */
class VisiblePage(val page: Int, val content: PageContent, val mapper: CoordinateMapper, val corner: Offset)

/** A canvas position as seen by a page. [point] is in pixels from the page's corner and may lie outside it. */
class PageHit(val page: Int, val content: PageContent, val mapper: CoordinateMapper, val point: ViewPoint)
