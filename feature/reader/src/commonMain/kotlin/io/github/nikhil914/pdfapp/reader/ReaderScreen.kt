package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.ReadingMode
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    session: ReaderSession,
    onOpenUri: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by session.store.state.collectAsState()
    val focus = remember(session) { FocusRequester() }
    val scope = rememberCoroutineScope()
    val dispatch = session.store::dispatch

    LaunchedEffect(session) { focus.requestFocus() }
    LaunchedEffect(state.layout) { session.viewport.changeLayout(state.layout) }

    // The page is loaded separately, so its content can arrive after the hit is chosen.
    val hit = state.search.activeHit
    val geometry = hit?.let { state.content[it.page]?.geometry }
    LaunchedEffect(hit, geometry) {
        if (hit == null) return@LaunchedEffect
        val rect = hit.rects.firstOrNull()
        if (geometry == null || rect == null) {
            dispatch(ReaderAction.NeedContent(listOf(hit.page)))
            if (session.viewport.currentPage != hit.page) session.viewport.goTo(hit.page)
        } else {
            session.viewport.reveal(hit.page, CoordinateMapper(geometry, session.viewport.scale).toView(rect))
        }
    }

    Column(modifier.fillMaxSize()) {
        Toolbar(session, state) { scope.launch { onCopy(session.store.selectedText()) } }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (state.repaired) {
            Text(
                "This file was damaged and has been rebuilt for viewing. Some content may be missing.",
                Modifier.fillMaxWidth().padding(16.dp, 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < COMPACT_WIDTH
            val sidebar = state.sidebar
            Row(Modifier.fillMaxSize()) {
                if (sidebar != null && !compact) Sidebar(session, state, sidebar, Modifier.width(SIDEBAR_WIDTH).fillMaxHeight())
                DocumentCanvas(
                    session,
                    state,
                    onLink = { target ->
                        when (target) {
                            is LinkTarget.Page -> session.viewport.goTo(target.index)
                            is LinkTarget.Uri -> onOpenUri(target.value)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRequester(focus)
                        .onKeyEvent { handleKey(it, session.viewport, dispatch) }
                        .focusable(),
                )
            }
            if (sidebar != null && compact) {
                Box(
                    Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {
                        dispatch(ReaderAction.ShowSidebar(null))
                    },
                )
                Sidebar(session, state, sidebar, Modifier.width(SIDEBAR_WIDTH).fillMaxHeight())
            }
        }
    }
}

private fun handleKey(event: KeyEvent, viewport: Viewport, dispatch: (ReaderAction) -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val single = viewport.options.mode == LayoutMode.SinglePage
    when (event.key) {
        Key.PageDown, Key.Spacebar -> if (single) viewport.nextPage() else viewport.scrollBy(Offset(0f, viewport.size.height * 0.9f))
        Key.PageUp -> if (single) viewport.previousPage() else viewport.scrollBy(Offset(0f, -viewport.size.height * 0.9f))
        Key.DirectionDown -> viewport.scrollBy(Offset(0f, KEY_STEP))
        Key.DirectionUp -> viewport.scrollBy(Offset(0f, -KEY_STEP))
        Key.DirectionRight -> if (viewport.options.rightToLeft) viewport.previousPage() else viewport.nextPage()
        Key.DirectionLeft -> if (viewport.options.rightToLeft) viewport.nextPage() else viewport.previousPage()
        Key.MoveHome -> viewport.goTo(0)
        Key.MoveEnd -> viewport.goTo(viewport.pageCount - 1)
        Key.Escape -> {
            dispatch(ReaderAction.Select(null))
            dispatch(ReaderAction.ShowSidebar(null))
        }
        else -> return false
    }
    return true
}

@Composable
private fun Toolbar(session: ReaderSession, state: ReaderState, onCopy: () -> Unit) {
    val viewport = session.viewport
    val dispatch = session.store::dispatch
    var menuOpen by remember { mutableStateOf(false) }
    var askingPage by remember { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ dispatch(ReaderAction.ShowSidebar(if (state.sidebar == null) SidebarTab.Outline else null)) }) {
                Icon(Icons.Default.Menu, "Show or hide the sidebar")
            }
            TextButton({ askingPage = true }) { Text("${state.currentPage + 1} / ${state.pageCount}") }
            Box(Modifier.weight(1f))
            if (state.selection != null) TextButton(onCopy) { Text("Copy") }
            TextButton(viewport::zoomOut) { Text("−") }
            Text("${(viewport.zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
            TextButton(viewport::zoomIn) { Text("+") }
            IconButton({ dispatch(ReaderAction.ShowSidebar(SidebarTab.Search)) }) { Icon(Icons.Default.Search, "Find") }
            IconButton({ dispatch(ReaderAction.ToggleBookmark) }) {
                Icon(
                    Icons.Default.Star,
                    if (state.isBookmarked) "Remove bookmark" else "Bookmark this page",
                    tint = if (state.isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
            }
            Box {
                IconButton({ menuOpen = true }) { Icon(Icons.Default.MoreVert, "View options") }
                ViewMenu(session, state, menuOpen) { menuOpen = false }
            }
        }
    }
    if (askingPage) {
        GoToPage(state.pageCount, onDismiss = { askingPage = false }) {
            askingPage = false
            viewport.goTo(it)
        }
    }
}

@Composable
private fun ViewMenu(session: ReaderSession, state: ReaderState, open: Boolean, onClose: () -> Unit) {
    val viewport = session.viewport
    val dispatch = session.store::dispatch
    val layout = state.layout

    @Composable
    fun entry(label: String, checked: Boolean, action: () -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = { if (checked) Text("✓") },
        onClick = {
            action()
            onClose()
        },
    )

    DropdownMenu(open, onClose) {
        entry("Fit width", viewport.fit == FitMode.Width) { viewport.fitTo(FitMode.Width) }
        entry("Fit page", viewport.fit == FitMode.Page) { viewport.fitTo(FitMode.Page) }
        HorizontalDivider()
        for (mode in LayoutMode.entries) {
            entry(mode.label, layout.mode == mode) { dispatch(ReaderAction.SetLayout(layout.copy(mode = mode))) }
        }
        if (layout.mode == LayoutMode.Spread) {
            entry("Cover on its own", layout.coverAlone) {
                dispatch(ReaderAction.SetLayout(layout.copy(coverAlone = !layout.coverAlone)))
            }
        }
        entry("Right to left", layout.rightToLeft) {
            dispatch(ReaderAction.SetLayout(layout.copy(rightToLeft = !layout.rightToLeft)))
        }
        HorizontalDivider()
        for (mode in ReadingMode.entries) {
            entry(mode.label, state.readingMode == mode) { dispatch(ReaderAction.SetReadingMode(mode)) }
        }
    }
}

@Composable
private fun GoToPage(pageCount: Int, onDismiss: () -> Unit, onPage: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val page = text.toIntOrNull()?.takeIf { it in 1..pageCount }
    val submit = { if (page != null) onPage(page - 1) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                label = { Text("1 to $pageCount") },
                singleLine = true,
                isError = text.isNotEmpty() && page == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(submit, enabled = page != null) { Text("Go") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private val LayoutMode.label: String
    get() = when (this) {
        LayoutMode.Continuous -> "Continuous"
        LayoutMode.SinglePage -> "Single page"
        LayoutMode.Spread -> "Two pages"
        LayoutMode.Horizontal -> "Horizontal"
    }

private val ReadingMode.label: String
    get() = when (this) {
        ReadingMode.Light -> "Light"
        ReadingMode.Sepia -> "Sepia"
        ReadingMode.Dark -> "Dark"
        ReadingMode.SmartInvert -> "Smart invert"
    }

private val COMPACT_WIDTH = 640.dp
private val SIDEBAR_WIDTH = 300.dp
private const val KEY_STEP = 80f
