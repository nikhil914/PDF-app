package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.SearchHit
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sidebar(session: ReaderSession, state: ReaderState, tab: SidebarTab, slots: ReaderSlots, modifier: Modifier = Modifier) {
    val tabs = SidebarTab.entries.filter { it != SidebarTab.Annotations || slots.annotations != null }
    val dispatch = session.store::dispatch
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(
                selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                for (entry in tabs) {
                    Tab(
                        selected = entry == tab,
                        onClick = { dispatch(ReaderAction.ShowSidebar(entry)) },
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(entry.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            when (tab) {
                SidebarTab.Outline -> OutlineList(state, session.viewport::goTo)
                SidebarTab.Pages -> Thumbnails(session, state)
                SidebarTab.Bookmarks -> Bookmarks(state, session.viewport::goTo)
                SidebarTab.Search -> SearchPanel(state.search, dispatch)
                SidebarTab.Annotations -> slots.annotations?.invoke()
            }
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun OutlineList(state: ReaderState, onPage: (Int) -> Unit) {
    if (state.outline.isEmpty()) return EmptyNote("This document has no table of contents.")
    val rows = remember(state.outline) {
        fun flatten(nodes: List<OutlineNode>, depth: Int): List<Pair<OutlineNode, Int>> =
            nodes.flatMap { listOf(it to depth) + flatten(it.children, depth + 1) }
        flatten(state.outline, 0)
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(rows) { (node, depth) ->
            val page = node.page
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = page != null) { page?.let(onPage) }
                    .padding(start = 16.dp + 16.dp * depth, end = 16.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(node.title.ifEmpty { "Untitled" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (page != null) {
                    Text(
                        "${page + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Thumbnails(session: ReaderSession, state: ReaderState) {
    val images = session.images
    val list = rememberLazyListState(state.currentPage)
    LaunchedEffect(session) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }.collectLatest(images::showThumbnails)
    }
    DisposableEffect(session) { onDispose { images.showThumbnails(emptyList()) } }
    LazyColumn(state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(state.pageSizes) { page, size ->
            val current = page == state.currentPage
            Column(
                Modifier.fillMaxWidth().clickable { session.viewport.goTo(page) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val edge = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(
                    Modifier
                        .width(THUMBNAIL_WIDTH)
                        .aspectRatio((size.width / size.height).coerceIn(0.2f, 5f))
                        .background(Color.White)
                        .border(if (current) 2.dp else 1.dp, edge),
                ) {
                    images.revision
                    images.preview(page)?.let { Image(it, "Page ${page + 1}", Modifier.fillMaxSize()) }
                }
                Text("${page + 1}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Bookmarks(state: ReaderState, onPage: (Int) -> Unit) {
    if (state.bookmarks.isEmpty()) return EmptyNote("Use the star to bookmark the current page.")
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(state.bookmarks) { page ->
            Text("Page ${page + 1}", Modifier.fillMaxWidth().clickable { onPage(page) }.padding(16.dp, 12.dp))
        }
    }
}

@Composable
private fun SearchPanel(search: SearchState, dispatch: (ReaderAction) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val query = search.query
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query.text,
            onValueChange = { dispatch(ReaderAction.Search(query.copy(text = it))) },
            label = { Text("Find in document") },
            isError = search.invalid,
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp, 12.dp, 16.dp, 4.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (enter && event.type == KeyEventType.KeyDown) dispatch(ReaderAction.StepSearch(!event.isShiftPressed))
                    enter
                },
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(query.matchCase, { dispatch(ReaderAction.Search(query.copy(matchCase = !query.matchCase))) }, { Text("Aa") })
            FilterChip(query.wholeWord, { dispatch(ReaderAction.Search(query.copy(wholeWord = !query.wholeWord))) }, { Text("Word") })
            FilterChip(query.regex, { dispatch(ReaderAction.Search(query.copy(regex = !query.regex))) }, { Text("Regex") })
        }
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(summary(search), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            IconButton({ dispatch(ReaderAction.StepSearch(false)) }, enabled = search.hits.isNotEmpty()) {
                Icon(Icons.Default.KeyboardArrowUp, "Previous result")
            }
            IconButton({ dispatch(ReaderAction.StepSearch(true)) }, enabled = search.hits.isNotEmpty()) {
                Icon(Icons.Default.KeyboardArrowDown, "Next result")
            }
        }
        LazyColumn {
            itemsIndexed(search.hits) { index, hit ->
                HitRow(hit, index == search.active) { dispatch(ReaderAction.SelectHit(index)) }
            }
        }
    }
}

private fun summary(search: SearchState): String = when {
    search.invalid -> "Not a valid regular expression"
    search.query.text.isBlank() -> ""
    search.hits.isEmpty() && search.running -> "Searching…"
    search.hits.isEmpty() -> "No results"
    search.running -> "${search.active + 1} of ${search.hits.size}, still searching"
    else -> "${search.active + 1} of ${search.hits.size}"
}

@Composable
private fun HitRow(hit: SearchHit, active: Boolean, onClick: () -> Unit) {
    val background = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Column(Modifier.fillMaxWidth().background(background).clickable(onClick = onClick).padding(16.dp, 8.dp)) {
        Text(
            buildAnnotatedString {
                append(hit.snippet.substring(0, hit.snippetMatch.first))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(hit.snippet.substring(hit.snippetMatch)) }
                append(hit.snippet.substring(hit.snippetMatch.last + 1))
            },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "Page ${hit.page + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val THUMBNAIL_WIDTH = 140.dp
