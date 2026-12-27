package io.github.nikhil914.pdfapp.reader

import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageLink
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.SearchHit
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.TextSelection

enum class SidebarTab { Outline, Pages, Bookmarks, Search, Annotations }

data class PageContent(
    val geometry: PageGeometry,
    val text: PageText,
    val links: List<PageLink>,
    val images: List<PdfRect>,
)

data class SearchState(
    val query: SearchQuery = SearchQuery(""),
    val hits: List<SearchHit> = emptyList(),
    val active: Int = -1,
    val scannedPages: Int = 0,
    val running: Boolean = false,
    val invalid: Boolean = false,
    /** The active hit still has to be scrolled to. */
    val revealing: Boolean = false,
) {
    val activeHit: SearchHit? get() = hits.getOrNull(active)
}

data class ReaderState(
    val title: String,
    val pageSizes: List<PdfPageSize>,
    val repaired: Boolean = false,
    val currentPage: Int = 0,
    val layout: LayoutOptions = LayoutOptions(),
    val readingMode: ReadingMode = ReadingMode.Light,
    val outline: List<OutlineNode> = emptyList(),
    val bookmarks: List<Int> = emptyList(),
    val sidebar: SidebarTab? = null,
    val search: SearchState = SearchState(),
    val selection: TextSelection? = null,
    val content: Map<Int, PageContent> = emptyMap(),
) {
    val pageCount: Int get() = pageSizes.size
    val isBookmarked: Boolean get() = currentPage in bookmarks
}

sealed interface ReaderAction {
    /** The document got another name, as after Save as. */
    data class Rename(val title: String) : ReaderAction

    data class PageShown(val page: Int) : ReaderAction

    data class SetLayout(val options: LayoutOptions) : ReaderAction

    data class SetReadingMode(val mode: ReadingMode) : ReaderAction

    data class ShowSidebar(val tab: SidebarTab?) : ReaderAction

    data object ToggleBookmark : ReaderAction

    /** Replaces all bookmarks, given in page order. */
    data class SetBookmarks(val pages: List<Int>) : ReaderAction

    /** Finds [query], and goes to the first hit when [reveal] is set. */
    data class Search(val query: SearchQuery, val reveal: Boolean = true) : ReaderAction

    data class StepSearch(val forward: Boolean) : ReaderAction

    data class SelectHit(val index: Int) : ReaderAction

    data object HitRevealed : ReaderAction

    data class Select(val selection: TextSelection?) : ReaderAction

    data class NeedContent(val pages: List<Int>) : ReaderAction
}
