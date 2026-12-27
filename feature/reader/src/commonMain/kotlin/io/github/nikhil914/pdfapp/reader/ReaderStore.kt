package io.github.nikhil914.pdfapp.reader

import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.TextSearcher
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.RenderPriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SelectedLines(val page: Int, val geometry: PageGeometry, val rects: List<PdfRect>)

/** The state of one open document. Actions are handled on [scope]'s thread, which must be a single one. */
class ReaderStore(
    private val document: PdfDocumentHandle,
    private val scope: CoroutineScope,
    name: String,
    initialPage: Int = 0,
    layout: LayoutOptions = LayoutOptions(),
    readingMode: ReadingMode = ReadingMode.Light,
    bookmarks: List<Int> = emptyList(),
) {
    private val mutableState = MutableStateFlow(
        ReaderState(
            title = name,
            pageSizes = document.pageSizes,
            repaired = document.repaired,
            currentPage = initialPage.coerceIn(0, (document.pageCount - 1).coerceAtLeast(0)),
            layout = layout,
            readingMode = readingMode,
            bookmarks = bookmarks.filter { it in document.pageSizes.indices },
        ),
    )
    private val loading = HashSet<Int>()
    private var searchJob: Job? = null

    val state: StateFlow<ReaderState> = mutableState.asStateFlow()

    init {
        scope.launch {
            val outline = attempt { document.outline() }.orEmpty()
            mutableState.update { it.copy(outline = outline) }
        }
    }

    fun dispatch(action: ReaderAction) {
        when (action) {
            is ReaderAction.Rename -> mutableState.update { it.copy(title = action.title) }
            is ReaderAction.PageShown -> mutableState.update { it.copy(currentPage = action.page) }
            is ReaderAction.SetLayout -> mutableState.update { it.copy(layout = action.options) }
            is ReaderAction.SetReadingMode -> mutableState.update { it.copy(readingMode = action.mode) }
            is ReaderAction.ShowSidebar -> mutableState.update { it.copy(sidebar = action.tab) }
            ReaderAction.ToggleBookmark -> mutableState.update { state ->
                val page = state.currentPage
                state.copy(bookmarks = if (page in state.bookmarks) state.bookmarks - page else (state.bookmarks + page).sorted())
            }
            is ReaderAction.SetBookmarks -> mutableState.update { it.copy(bookmarks = action.pages) }
            is ReaderAction.Search -> search(action.query, action.reveal)
            is ReaderAction.StepSearch -> step(if (action.forward) 1 else -1)
            is ReaderAction.SelectHit -> mutableState.update {
                it.copy(search = it.search.copy(active = action.index, revealing = true))
            }
            ReaderAction.HitRevealed -> mutableState.update { it.copy(search = it.search.copy(revealing = false)) }
            is ReaderAction.Select -> mutableState.update { it.copy(selection = action.selection) }
            is ReaderAction.NeedContent -> action.pages.forEach(::load)
        }
    }

    /** The document is a file with another name now. */
    fun rename(name: String) = mutableState.update { it.copy(title = name) }

    /** The selected text, reading pages that have not been shown yet. */
    suspend fun selectedText(): String {
        val selection = state.value.selection ?: return ""
        return selection.pages.mapNotNull { page ->
            val text = state.value.content[page]?.text ?: attempt { document.text(page) } ?: return@mapNotNull null
            selection.rangeOn(page, text.length)?.let { text.text.substring(it) }
        }.joinToString("\n").replace("\r\n", "\n").replace('\r', '\n')
    }

    /** The lines of the selection by page, or null when a page of it cannot be read. */
    suspend fun selectedRects(): Map<Int, List<PdfRect>>? {
        val selection = state.value.selection ?: return emptyMap()
        return selection.pages.associateWith { page ->
            val text = state.value.content[page]?.text ?: attempt { document.text(page) } ?: return null
            selection.rangeOn(page, text.length)?.let(text::rects).orEmpty()
        }
    }

    /** The boxes of the selected lines on each page. */
    suspend fun selectedLines(): List<SelectedLines> {
        val selection = state.value.selection ?: return emptyList()
        return selection.pages.mapNotNull { page ->
            val known = state.value.content[page]
            val text = known?.text ?: attempt { document.text(page) } ?: return@mapNotNull null
            val geometry = known?.geometry ?: attempt { document.geometry(page) } ?: return@mapNotNull null
            selection.rangeOn(page, text.length)?.let { SelectedLines(page, geometry, text.rects(it)) }
        }
    }

    /** The text of any page; null when it cannot be read. */
    suspend fun pageText(page: Int, priority: RenderPriority = RenderPriority.Visible): PageText? =
        state.value.content[page]?.text ?: attempt { document.text(page, priority) }

    /** The box and rotation of any page; null when it cannot be read. */
    suspend fun pageGeometry(page: Int): PageGeometry? = state.value.content[page]?.geometry ?: attempt { document.geometry(page) }

    private fun load(page: Int) {
        if (page !in document.pageSizes.indices || page in state.value.content || !loading.add(page)) return
        scope.launch {
            val content = attempt {
                PageContent(document.geometry(page), document.text(page), document.links(page), document.imageBounds(page))
            }
            loading.remove(page)
            if (content == null) return@launch
            mutableState.update { state ->
                val kept = if (state.content.size < MAX_CONTENT) {
                    state.content
                } else {
                    // Far pages first; they load again when shown.
                    val near = state.content.keys.sortedBy { kotlin.math.abs(it - page) }.take(MAX_CONTENT / 2).toSet()
                    state.content.filterKeys { it in near }
                }
                state.copy(content = kept + (page to content))
            }
        }
    }

    private fun search(query: SearchQuery, reveal: Boolean) {
        searchJob?.cancel()
        val searcher = TextSearcher.compile(query)
        val invalid = searcher == null && query.text.isNotBlank()
        mutableState.update {
            it.copy(search = SearchState(query, running = searcher != null, invalid = invalid, revealing = reveal))
        }
        if (searcher == null) return
        val from = state.value.currentPage
        searchJob = scope.launch {
            delay(TYPING_PAUSE)
            for (page in document.pageSizes.indices) {
                val hits = attempt {
                    val text = document.text(page, RenderPriority.Background)
                    withContext(Dispatchers.Default) { searcher.search(page, text) }
                }.orEmpty()
                mutableState.update { state ->
                    val all = state.search.hits + hits
                    val active = if (state.search.active >= 0) state.search.active else all.indexOfFirst { it.page >= from }
                    val full = all.size >= MAX_HITS
                    state.copy(search = state.search.copy(hits = all, active = active, scannedPages = page + 1, running = !full))
                }
                if (state.value.search.hits.size >= MAX_HITS) break
            }
            mutableState.update { state ->
                val search = state.search
                val active = if (search.active < 0 && search.hits.isNotEmpty()) 0 else search.active
                state.copy(search = search.copy(running = false, active = active))
            }
        }
    }

    private fun step(by: Int) = mutableState.update { state ->
        val search = state.search
        if (search.hits.isEmpty()) return@update state
        state.copy(search = search.copy(active = (search.active + by).mod(search.hits.size), revealing = true))
    }

    /** One unreadable page must not take the reader down. */
    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        null
    }

    private companion object {
        const val MAX_CONTENT = 60
        const val MAX_HITS = 5_000
        const val TYPING_PAUSE = 200L
    }
}
