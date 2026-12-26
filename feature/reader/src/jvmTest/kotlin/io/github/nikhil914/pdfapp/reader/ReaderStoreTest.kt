package io.github.nikhil914.pdfapp.reader

import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderStoreTest {
    private fun TestScope.store(document: FakeDocument, page: Int = 0) =
        ReaderStore(document, backgroundScope, "test.pdf", initialPage = page)

    private suspend fun ReaderStore.find(text: String, regex: Boolean = false): SearchState {
        dispatch(ReaderAction.Search(SearchQuery(text, regex = regex)))
        return state.first { !it.search.running }.search
    }

    @Test
    fun searchStartsAtTheCurrentPageAndWraps() = runTest {
        val store = store(FakeDocument(listOf("one fox", "none", "a fox and a fox")), page = 1)
        val found = store.find("fox")
        assertEquals(listOf(0, 2, 2), found.hits.map { it.page })
        assertEquals(1, found.active)
        repeat(2) { store.dispatch(ReaderAction.StepSearch(forward = true)) }
        assertEquals(0, store.state.value.search.active)
        store.dispatch(ReaderAction.StepSearch(forward = false))
        assertEquals(2, store.state.value.search.active)
    }

    @Test
    fun anUnreadablePageDoesNotStopTheSearch() = runTest {
        val store = store(FakeDocument(listOf("fox", "fox", "fox"), broken = setOf(1)))
        assertEquals(listOf(0, 2), store.find("fox").hits.map { it.page })
    }

    @Test
    fun aBrokenExpressionIsReportedNotThrown() = runTest {
        val store = store(FakeDocument(listOf("fox")))
        val search = store.find("(fox", regex = true)
        assertTrue(search.invalid)
        assertEquals(emptyList(), search.hits)
    }

    @Test
    fun copiedTextSpansPagesInEitherDirection() = runTest {
        val store = store(FakeDocument(listOf("hello world", "middle", "last page")))
        store.dispatch(ReaderAction.Select(TextSelection(TextPosition(2, 3), TextPosition(0, 6))))
        assertEquals("world\nmiddle\nlast", store.selectedText())
    }

    @Test
    fun bookmarksToggleAndStaySorted() = runTest {
        val store = store(FakeDocument(List(5) { "" }))
        for (page in listOf(3, 1)) {
            store.dispatch(ReaderAction.PageShown(page))
            store.dispatch(ReaderAction.ToggleBookmark)
        }
        assertEquals(listOf(1, 3), store.state.value.bookmarks)
        store.dispatch(ReaderAction.ToggleBookmark)
        assertEquals(listOf(3), store.state.value.bookmarks)
        assertFalse(store.state.value.isBookmarked)
    }
}
