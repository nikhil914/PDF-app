package io.github.nikhil914.pdfapp.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.data.FileOrder
import io.github.nikhil914.pdfapp.data.HomeSettings
import io.github.nikhil914.pdfapp.data.RecentFile
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Artwork
import io.github.nikhil914.pdfapp.designsystem.AppMenu
import io.github.nikhil914.pdfapp.designsystem.AppSnackbarHost
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.FileCard
import io.github.nikhil914.pdfapp.designsystem.FileRow
import io.github.nikhil914.pdfapp.designsystem.FileSummary
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.PagePreview
import io.github.nikhil914.pdfapp.designsystem.ReadingProgress
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.ToolTile
import io.github.nikhil914.pdfapp.designsystem.WideToolTile
import io.github.nikhil914.pdfapp.designsystem.WidthClass
import io.github.nikhil914.pdfapp.library.resources.Res
import io.github.nikhil914.pdfapp.library.resources.app_name
import io.github.nikhil914.pdfapp.library.resources.clear_search
import io.github.nikhil914.pdfapp.library.resources.continue_reading
import io.github.nikhil914.pdfapp.library.resources.favourites
import io.github.nikhil914.pdfapp.library.resources.file_favourite
import io.github.nikhil914.pdfapp.library.resources.file_menu
import io.github.nikhil914.pdfapp.library.resources.file_open
import io.github.nikhil914.pdfapp.library.resources.file_remove
import io.github.nikhil914.pdfapp.library.resources.file_removed
import io.github.nikhil914.pdfapp.library.resources.file_unfavourite
import io.github.nikhil914.pdfapp.library.resources.no_favourites_text
import io.github.nikhil914.pdfapp.library.resources.no_favourites_title
import io.github.nikhil914.pdfapp.library.resources.no_files_text
import io.github.nikhil914.pdfapp.library.resources.no_files_title
import io.github.nikhil914.pdfapp.library.resources.nothing_found_text
import io.github.nikhil914.pdfapp.library.resources.nothing_found_title
import io.github.nikhil914.pdfapp.library.resources.open_pdf
import io.github.nikhil914.pdfapp.library.resources.page_of
import io.github.nikhil914.pdfapp.library.resources.recent_files
import io.github.nikhil914.pdfapp.library.resources.search_files
import io.github.nikhil914.pdfapp.library.resources.settings
import io.github.nikhil914.pdfapp.library.resources.show_all
import io.github.nikhil914.pdfapp.library.resources.show_grid
import io.github.nikhil914.pdfapp.library.resources.show_list
import io.github.nikhil914.pdfapp.library.resources.sort
import io.github.nikhil914.pdfapp.library.resources.sort_name
import io.github.nikhil914.pdfapp.library.resources.sort_opened
import io.github.nikhil914.pdfapp.library.resources.tool_scan_text
import io.github.nikhil914.pdfapp.library.resources.tools
import io.github.nikhil914.pdfapp.library.resources.try_sample
import io.github.nikhil914.pdfapp.library.resources.undo
import org.jetbrains.compose.resources.stringResource

/** What the start page asks the app to do. */
class LibraryActions(
    val onPick: () -> Unit,
    val onOpen: (RecentFile) -> Unit,
    val onTool: (HomeTool) -> Unit,
    val onSample: () -> Unit,
    val onFavourite: (RecentFile, Boolean) -> Unit,
    val onRemove: (RecentFile) -> Unit,
    val onUndoRemoval: () -> Unit,
    /** The offer to undo is gone. */
    val onRemovalSettled: () -> Unit,
    val onSettings: (HomeSettings) -> Unit,
    val onIntroduced: () -> Unit,
    val onOpenSettings: () -> Unit,
)

/**
 * The start page.
 *
 * @param recent null when files cannot be opened again from here
 * @param introduced false until the introduction has been seen
 * @param removed the file that was just taken off the list, while that can be undone
 * @param preview the first page of a file; asked again when [previewVersion] changes
 * @param welcome shown in place of the files when there can be none
 */
@Composable
fun LibraryScreen(
    recent: List<RecentFile>?,
    settings: HomeSettings,
    introduced: Boolean,
    removed: RecentFile?,
    actions: LibraryActions,
    preview: suspend (RecentFile) -> ImageBitmap?,
    previewVersion: Int,
    modifier: Modifier = Modifier,
    welcome: String? = null,
) {
    if (!introduced && recent.isNullOrEmpty()) {
        return Introduction(actions.onIntroduced, onPick = actions.onPick, onSample = actions.onSample, modifier = modifier)
    }
    val snackbars = remember { SnackbarHostState() }
    RemovalNotice(removed, snackbars, actions)

    @Composable
    fun summary(file: RecentFile): FileSummary {
        val image by produceState<ImageBitmap?>(null, file.location, file.locked, previewVersion) {
            value = if (file.locked) null else preview(file)
        }
        return file.summary(image)
    }

    var query by rememberSaveable { mutableStateOf("") }
    var favouritesOnly by rememberSaveable { mutableStateOf(false) }
    OnBack(favouritesOnly) { favouritesOnly = false }
    var typing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    // Already while the field is empty: whoever comes after the keyboard would be asked before it.
    OnBack(typing || query.isNotEmpty()) {
        query = ""
        focus.clearFocus()
    }
    val files = recent.orEmpty()
    val shown = remember(files, query, favouritesOnly, settings.order) { files.matching(query, favouritesOnly, settings.order) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = WidthClass.of(maxWidth)
        val compact = width == WidthClass.Compact
        // Large letters need wider tiles, or long words are cut in two.
        val toolColumns = if (!compact) 6 else if (LocalDensity.current.fontScale > LARGE_LETTERS) 2 else 3
        val margin = maxOf(if (compact) Space.Large else Space.XLarge, (maxWidth - CONTENT_WIDTH) / 2)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (settings.asList) minOf(LIST_WIDTH, maxWidth - margin * 2) else CARD_WIDTH),
            contentPadding = PaddingValues(margin, Space.Large, margin, Space.XXLarge),
            horizontalArrangement = Arrangement.spacedBy(Space.Medium),
            verticalArrangement = Arrangement.spacedBy(if (settings.asList) Space.XSmall else Space.Medium),
        ) {
            wide("header") { Header(withButton = files.isNotEmpty(), actions) }
            if (files.isEmpty()) {
                wide("empty") { NoFiles(welcome, actions, withSample = welcome == null) }
                wide("tools") { ToolGrid(actions.onTool, toolColumns) }
                return@LazyVerticalGrid
            }
            val last = files.maxBy { it.openedAt }
            if (query.isNotBlank()) {
                // What was found stands at the top, or the keyboard would cover it.
            } else if (width == WidthClass.Expanded) {
                wide("last and tools") {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.XLarge)) {
                        ContinueCard(last, summary(last), actions, Modifier.weight(1f).fillMaxHeight(), large = true)
                        ToolGrid(actions.onTool, columns = 3, Modifier.weight(1f))
                    }
                }
            } else {
                wide("last") { ContinueCard(last, summary(last), actions, Modifier.fillMaxWidth()) }
                wide("tools") { ToolGrid(actions.onTool, toolColumns) }
            }
            // A single file is already on the card above.
            if (files.size > 1) {
                wide("files") {
                    FilesHeader(
                        settings,
                        query,
                        favouritesOnly,
                        compact,
                        actions.onSettings,
                        onQuery = { query = it },
                        onTyping = { typing = it },
                        onFavourites = { favouritesOnly = it },
                    )
                }
                if (shown.isEmpty()) {
                    wide("nothing") {
                        NothingFound(query) {
                            query = ""
                            favouritesOnly = false
                        }
                    }
                }
                items(shown, key = { it.location }) { file ->
                    val menu = @Composable { FileMenu(file, actions) }
                    if (settings.asList) {
                        FileRow(summary(file), { actions.onOpen(file) }, Modifier.animateItem(), menu)
                    } else {
                        FileCard(summary(file), { actions.onOpen(file) }, Modifier.animateItem(), menu)
                    }
                }
            }
        }
        AppSnackbarHost(
            snackbars,
            Modifier.align(Alignment.BottomCenter).padding(bottom = Space.Small).widthIn(max = 560.dp),
        )
    }
}

/** An item as wide as the grid. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun RemovalNotice(removed: RecentFile?, snackbars: SnackbarHostState, actions: LibraryActions) {
    val message = removed?.let { stringResource(Res.string.file_removed, it.title) }
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(removed) {
        if (message == null) return@LaunchedEffect
        when (snackbars.showSnackbar(message, undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> actions.onUndoRemoval()
            SnackbarResult.Dismissed -> actions.onRemovalSettled()
        }
    }
    DisposableEffect(actions) { onDispose { actions.onRemovalSettled() } }
}

@Composable
private fun Header(withButton: Boolean, actions: LibraryActions) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(Res.string.app_name),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
        )
        IconAction(AppIcons.Settings, stringResource(Res.string.settings), actions.onOpenSettings, Modifier.padding(end = Space.XSmall))
        if (withButton) OpenButton(actions.onPick)
    }
}

@Composable
private fun OpenButton(onPick: () -> Unit) = Button(onPick, contentPadding = PaddingValues(Space.Large, Space.Medium)) {
    Icon(AppIcons.OpenFile, null, Modifier.padding(end = Space.Small).size(20.dp))
    Text(stringResource(Res.string.open_pdf))
}

@Composable
private fun NoFiles(welcome: String?, actions: LibraryActions, withSample: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.extraLarge)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraLarge),
        contentAlignment = Alignment.Center,
    ) {
        EmptyState(
            Artwork.Empty,
            stringResource(if (withSample) Res.string.no_files_title else Res.string.open_pdf),
            welcome ?: stringResource(Res.string.no_files_text),
        ) {
            OpenButton(actions.onPick)
            if (withSample) OutlinedButton(actions.onSample) { Text(stringResource(Res.string.try_sample)) }
        }
    }
}

@Composable
private fun ContinueCard(file: RecentFile, summary: FileSummary, actions: LibraryActions, modifier: Modifier, large: Boolean = false) {
    val shape = MaterialTheme.shapes.extraLarge
    Row(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(role = Role.Button) { actions.onOpen(file) }
            .padding(Space.Large),
        horizontalArrangement = Arrangement.spacedBy(Space.Large),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagePreview(summary.preview, summary.locked, if (large) Modifier.size(156.dp, 208.dp) else Modifier.size(96.dp, 128.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.XSmall)) {
            val color = MaterialTheme.colorScheme.onPrimaryContainer
            Text(stringResource(Res.string.continue_reading), color = color, style = MaterialTheme.typography.labelMedium)
            Text(
                summary.name,
                color = color,
                maxLines = if (large) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            )
            Text(summary.detail, color = color, style = MaterialTheme.typography.bodyMedium)
            ReadingProgress(summary.progress, Modifier.padding(top = Space.Small).fillMaxWidth())
        }
        Box(Modifier.align(Alignment.Top)) { FileMenu(file, actions) }
    }
}

@Composable
private fun ToolGrid(onTool: (HomeTool) -> Unit, columns: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.Medium)) {
        Title(stringResource(Res.string.tools))
        // Scanning starts without a file. In a row of its own it is easy to find, and the others fill whole rows.
        val scan = HomeTool.Scan
        WideToolTile(scan.icon, stringResource(scan.label), stringResource(Res.string.tool_scan_text), scan.family, { onTool(scan) }, Modifier.fillMaxWidth())
        for (row in (HomeTool.entries - scan).chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.Medium)) {
                for (tool in row) ToolTile(tool.icon, stringResource(tool.label), tool.family, { onTool(tool) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun FilesHeader(
    settings: HomeSettings,
    query: String,
    favouritesOnly: Boolean,
    compact: Boolean,
    onSettings: (HomeSettings) -> Unit,
    onQuery: (String) -> Unit,
    onTyping: (Boolean) -> Unit,
    onFavourites: (Boolean) -> Unit,
) {
    @Composable
    fun choices() {
        FilterChip(favouritesOnly, { onFavourites(!favouritesOnly) }, { Text(stringResource(Res.string.favourites)) })
        SortMenu(settings.order) { onSettings(settings.copy(order = it)) }
        IconAction(
            if (settings.asList) AppIcons.Grid else AppIcons.List,
            stringResource(if (settings.asList) Res.string.show_grid else Res.string.show_list),
            { onSettings(settings.copy(asList = !settings.asList)) },
        )
    }
    Column(Modifier.padding(top = Space.Medium)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.XSmall)) {
            Title(stringResource(Res.string.recent_files), Modifier.weight(1f))
            if (!compact) NameSearch(query, onQuery, Modifier.width(280.dp).padding(end = Space.Small).onFocusChanged { onTyping(it.isFocused) })
            choices()
        }
        if (compact) NameSearch(query, onQuery, Modifier.fillMaxWidth().padding(vertical = Space.Small).onFocusChanged { onTyping(it.isFocused) })
    }
}

@Composable
private fun NameSearch(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        query,
        onQuery,
        modifier,
        placeholder = { Text(stringResource(Res.string.search_files), maxLines = 1) },
        leadingIcon = { Icon(AppIcons.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({ IconAction(AppIcons.Close, stringResource(Res.string.clear_search), { onQuery("") }) }),
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
    )
}

@Composable
private fun SortMenu(order: FileOrder, onOrder: (FileOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(AppIcons.Sort, stringResource(Res.string.sort), { open = true })
        AppMenu(open, { open = false }) {
            for ((entry, label) in listOf(FileOrder.LastOpened to Res.string.sort_opened, FileOrder.Name to Res.string.sort_name)) {
                MenuEntry(
                    stringResource(label),
                    icon = null,
                    onClick = {
                        open = false
                        onOrder(entry)
                    },
                    checked = entry == order,
                )
            }
        }
    }
}

@Composable
private fun FileMenu(file: RecentFile, actions: LibraryActions) {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun entry(text: String, icon: ImageVector, action: () -> Unit) = MenuEntry(
        text,
        icon,
        onClick = {
            open = false
            action()
        },
    )
    Box {
        IconAction(AppIcons.More, stringResource(Res.string.file_menu, file.title), { open = true })
        AppMenu(open, { open = false }) {
            entry(stringResource(Res.string.file_open), AppIcons.OpenFile) { actions.onOpen(file) }
            if (file.favourite) {
                entry(stringResource(Res.string.file_unfavourite), AppIcons.StarFilled) { actions.onFavourite(file, false) }
            } else {
                entry(stringResource(Res.string.file_favourite), AppIcons.Star) { actions.onFavourite(file, true) }
            }
            entry(stringResource(Res.string.file_remove), AppIcons.Close) { actions.onRemove(file) }
        }
    }
}

@Composable
private fun NothingFound(query: String, onShowAll: () -> Unit) {
    val searching = query.isNotBlank()
    val showAll = @Composable { OutlinedButton(onShowAll) { Text(stringResource(Res.string.show_all)) } }
    if (searching) {
        EmptyState(
            Artwork.NothingFound,
            stringResource(Res.string.nothing_found_title),
            stringResource(Res.string.nothing_found_text, query.trim()),
            Modifier.fillMaxWidth(),
            showAll,
        )
    } else {
        EmptyState(
            AppIcons.Star,
            stringResource(Res.string.no_favourites_title),
            stringResource(Res.string.no_favourites_text),
            Modifier.fillMaxWidth(),
            ToolFamily.Sign,
            showAll,
        )
    }
}

/** Every file here is a PDF, so its ending only takes room. */
private val RecentFile.title: String get() = if (name.endsWith(".pdf", ignoreCase = true)) name.dropLast(4) else name

@Composable
private fun RecentFile.summary(preview: ImageBitmap?) = FileSummary(
    title,
    stringResource(Res.string.page_of, page + 1, pageCount),
    if (pageCount > 0) (page + 1f) / pageCount else 0f,
    preview,
    locked,
    favourite,
)

internal fun List<RecentFile>.matching(query: String, favouritesOnly: Boolean, order: FileOrder): List<RecentFile> {
    val words = query.trim()
    val found = filter { (!favouritesOnly || it.favourite) && it.name.contains(words, ignoreCase = true) }
    return when (order) {
        FileOrder.LastOpened -> found
        FileOrder.Name -> found.sortedBy { it.name.lowercase() }
    }
}

private val CONTENT_WIDTH: Dp = 1080.dp
private val CARD_WIDTH: Dp = 156.dp
private val LIST_WIDTH: Dp = 380.dp
private const val LARGE_LETTERS = 1.3f
