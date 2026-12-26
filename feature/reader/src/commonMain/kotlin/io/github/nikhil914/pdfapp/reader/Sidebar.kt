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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.designsystem.lineIcon
import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.bookmark_page
import io.github.nikhil914.pdfapp.reader.resources.bookmarks
import io.github.nikhil914.pdfapp.reader.resources.close
import io.github.nikhil914.pdfapp.reader.resources.comments
import io.github.nikhil914.pdfapp.reader.resources.contents
import io.github.nikhil914.pdfapp.reader.resources.no_bookmarks
import io.github.nikhil914.pdfapp.reader.resources.no_contents
import io.github.nikhil914.pdfapp.reader.resources.page
import io.github.nikhil914.pdfapp.reader.resources.pages
import io.github.nikhil914.pdfapp.reader.resources.search
import io.github.nikhil914.pdfapp.reader.resources.unbookmark_page
import io.github.nikhil914.pdfapp.reader.resources.untitled
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The panel beside the pages, or over them on a phone, where [onPage] closes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sidebar(
    session: ReaderSession,
    state: ReaderState,
    tab: SidebarTab,
    slots: ReaderSlots,
    onPage: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Search has the panel to itself; its button is always in reach.
    val tabs = SidebarTab.entries.filter { it != SidebarTab.Search && (it != SidebarTab.Annotations || slots.annotations != null) }
    val dispatch = session.store::dispatch
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = Space.Large, end = Space.XSmall, top = Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(tab.title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                IconAction(AppIcons.Close, stringResource(Res.string.close), onClose)
            }
            if (tab != SidebarTab.Search) {
                PrimaryTabRow(
                    selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    for (entry in tabs) {
                        Tab(entry == tab, { dispatch(ReaderAction.ShowSidebar(entry)) }, Modifier.height(TouchTarget)) {
                            Icon(entry.icon, stringResource(entry.title))
                        }
                    }
                }
            }
            when (tab) {
                SidebarTab.Outline -> OutlineList(state, onPage)
                SidebarTab.Pages -> Thumbnails(session, state, onPage)
                SidebarTab.Bookmarks -> Bookmarks(state, { dispatch(ReaderAction.ToggleBookmark) }, onPage)
                SidebarTab.Search -> SearchPanel(state.search, dispatch)
                SidebarTab.Annotations -> slots.annotations?.invoke()
            }
        }
    }
}

private val SidebarTab.title: StringResource
    get() = when (this) {
        SidebarTab.Outline -> Res.string.contents
        SidebarTab.Pages -> Res.string.pages
        SidebarTab.Bookmarks -> Res.string.bookmarks
        SidebarTab.Search -> Res.string.search
        SidebarTab.Annotations -> Res.string.comments
    }

private val SidebarTab.icon
    get() = when (this) {
        SidebarTab.Outline -> AppIcons.Contents
        SidebarTab.Pages -> AppIcons.Grid
        SidebarTab.Bookmarks -> AppIcons.Bookmark
        SidebarTab.Search -> AppIcons.Search
        SidebarTab.Annotations -> CommentsIcon
    }

@Composable
private fun EmptyNote(text: StringResource) =
    Text(stringResource(text), Modifier.padding(Space.Large), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun OutlineList(state: ReaderState, onPage: (Int) -> Unit) {
    if (state.outline.isEmpty()) return EmptyNote(Res.string.no_contents)
    val rows = remember(state.outline) {
        fun flatten(nodes: List<OutlineNode>, depth: Int): List<Pair<OutlineNode, Int>> =
            nodes.flatMap { listOf(it to depth) + flatten(it.children, depth + 1) }
        flatten(state.outline, 0)
    }
    // The chapter being read is the last one that has started.
    val current = rows.indexOfLast { (node, _) -> node.page?.let { it <= state.currentPage } == true }
    LazyColumn(contentPadding = PaddingValues(vertical = Space.Small)) {
        items(rows.size) { index ->
            val (node, depth) = rows[index]
            val page = node.page
            val here = index == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (here) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable(enabled = page != null) { page?.let(onPage) }
                    .heightIn(min = TouchTarget)
                    .padding(start = Space.Large + Space.Large * depth, end = Space.Large, top = Space.Small, bottom = Space.Small),
                horizontalArrangement = Arrangement.spacedBy(Space.Medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    node.title.ifEmpty { stringResource(Res.string.untitled) },
                    Modifier.weight(1f),
                    fontWeight = if (depth == 0) FontWeight.SemiBold else null,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (page != null) {
                    Text("${page + 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Thumbnails(session: ReaderSession, state: ReaderState, onPage: (Int) -> Unit) {
    val images = session.images
    val grid = rememberLazyGridState(state.currentPage)
    LaunchedEffect(session) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.map { it.index } }.collectLatest(images::showThumbnails)
    }
    DisposableEffect(session) { onDispose { images.showThumbnails(emptyList()) } }
    LazyVerticalGrid(
        GridCells.Fixed(2),
        state = grid,
        contentPadding = PaddingValues(Space.Large),
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalArrangement = Arrangement.spacedBy(Space.Medium),
    ) {
        itemsIndexed(state.pageSizes) { page, size ->
            val current = page == state.currentPage
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPage(page) }.padding(Space.XSmall),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val edge = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio((size.width / size.height).coerceIn(0.5f, 2f))
                        .background(Color.White)
                        .border(if (current) 3.dp else 1.dp, edge),
                ) {
                    images.revision
                    images.preview(page)?.let { Image(it, stringResource(Res.string.page, page + 1), Modifier.fillMaxSize()) }
                }
                Text(
                    "${page + 1}",
                    Modifier.padding(top = Space.XSmall),
                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun Bookmarks(state: ReaderState, onToggle: () -> Unit, onPage: (Int) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(vertical = Space.Small)) {
        item {
            FilledTonalButton(onToggle, Modifier.fillMaxWidth().padding(Space.Large, Space.Small)) {
                Icon(if (state.isBookmarked) AppIcons.BookmarkFilled else AppIcons.Bookmark, null)
                val label = if (state.isBookmarked) Res.string.unbookmark_page else Res.string.bookmark_page
                Text(stringResource(label, state.currentPage + 1), Modifier.padding(start = Space.Small))
            }
        }
        if (state.bookmarks.isEmpty()) item { EmptyNote(Res.string.no_bookmarks) }
        items(state.bookmarks) { page ->
            Row(
                Modifier.fillMaxWidth().clickable { onPage(page) }.heightIn(min = TouchTarget).padding(horizontal = Space.Large),
                horizontalArrangement = Arrangement.spacedBy(Space.Medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.BookmarkFilled, null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(Res.string.page, page + 1), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private val CommentsIcon = lineIcon("comments", "M4 5H20V16H12L8 20V16H4Z M8 9H16 M8 12H13")
