package io.github.nikhil914.pdfapp.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.Motion
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.WidthClass
import io.github.nikhil914.pdfapp.designsystem.isPhone
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.ok
import io.github.nikhil914.pdfapp.reader.resources.repaired
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * @param pane the document in use, which the bars and panels are about
 * @param pair set when [pane] is one of two documents on screen
 * @param onBack leaves the document; on a phone its button is at the top
 */
@Composable
fun ReaderScreen(
    pane: ReaderPane,
    onOpenUri: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    pair: ReaderPair? = null,
    onBack: (() -> Unit)? = null,
) {
    val session = pane.session
    val slots = pane.slots
    // Not a moment with the state of the document that was in use before.
    val state by key(session) { session.store.state.collectAsState() }
    val scope = rememberCoroutineScope()
    val dispatch = session.store::dispatch

    val closePanel = {
        // Results of a finished search would only be in the way, but a tool may still want them.
        if (state.sidebar == SidebarTab.Search && !slots.holdsBars) {
            for (searched in listOfNotNull(session, pair?.first?.session, pair?.second?.session).distinct()) {
                searched.store.dispatch(ReaderAction.Search(SearchQuery("")))
            }
        }
        dispatch(ReaderAction.ShowSidebar(null))
    }
    OnBack(state.selection != null) { dispatch(ReaderAction.Select(null)) }
    OnBack(state.sidebar != null, closePanel)

    // The page is loaded separately, so its content can arrive after the hit is chosen.
    val hit = state.search.activeHit
    val revealing = state.search.revealing
    val geometry = hit?.let { state.content[it.page]?.geometry }
    LaunchedEffect(session, hit, geometry, revealing) {
        if (hit == null || !revealing) return@LaunchedEffect
        val rect = hit.rects.firstOrNull()
        if (geometry == null || rect == null) {
            dispatch(ReaderAction.NeedContent(listOf(hit.page)))
            if (session.viewport.currentPage != hit.page) session.viewport.goTo(hit.page)
        } else {
            session.viewport.reveal(hit.page, CoordinateMapper(geometry, session.viewport.scale).toView(rect))
            dispatch(ReaderAction.HitRevealed)
        }
    }

    val copy: () -> Unit = { scope.launch { onCopy(session.store.selectedText()) } }
    BoxWithConstraints(modifier.fillMaxSize().onPreviewKeyEvent { pair?.handleKey(it) == true }) {
        val width = WidthClass.of(maxWidth)
        // Two documents next to each other have what belongs to both in a row above them, on a phone on its side too.
        if (isPhone(maxWidth) && (pair == null || width == WidthClass.Compact)) {
            PhoneReader(pane, pair, state, onOpenUri, copy, closePanel, onBack)
        } else {
            WideReader(pane, pair, state, onOpenUri, copy, closePanel, roomy = width == WidthClass.Expanded)
        }
    }
}

/** F6 goes to the other side, as it does between the parts of a window elsewhere. */
private fun ReaderPair.handleKey(event: KeyEvent): Boolean {
    if (event.key != Key.F6 || event.type != KeyEventType.KeyDown) return false
    onUse(!secondInUse)
    return true
}

/** The bars stand above the pages, and panels beside them. */
@Composable
private fun WideReader(
    pane: ReaderPane,
    pair: ReaderPair?,
    state: ReaderState,
    onOpenUri: (String) -> Unit,
    onCopy: () -> Unit,
    onClosePanel: () -> Unit,
    roomy: Boolean,
) {
    val session = pane.session
    val slots = pane.slots
    Column(Modifier.fillMaxSize()) {
        WideToolbar(session, state, slots, roomy)
        slots.tray?.invoke(false)
        slots.toolRow?.invoke()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RepairedNote(session, state)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            state.sidebar?.let { tab ->
                key(pane.id) {
                    Sidebar(session, state, tab, slots, { session.viewport.goTo(it) }, onClosePanel, Modifier.width(SIDEBAR_WIDTH).fillMaxHeight())
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (pair != null) PairHeader(pair)
                Panes(pane, pair, onOpenUri, onCopy, Modifier.weight(1f).fillMaxWidth())
            }
            // Two panels would leave a tablet no room for the pages.
            if (roomy || state.sidebar == null) {
                key(pane.id) { slots.sidePanel?.invoke(Modifier.width(SIDE_PANEL_WIDTH).fillMaxHeight(), false) }
            }
        }
        slots.footer?.invoke()
    }
}

/** The pages fill the screen. The bars lie over them and go away while reading on. */
@Composable
private fun PhoneReader(
    pane: ReaderPane,
    pair: ReaderPair?,
    state: ReaderState,
    onOpenUri: (String) -> Unit,
    onCopy: () -> Unit,
    onClosePanel: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val session = pane.session
    val slots = pane.slots
    val viewport = session.viewport
    val searching = state.sidebar == SidebarTab.Search
    val held = slots.holdsBars || state.sidebar != null
    var wanted by remember { mutableStateOf(true) }
    var top by remember { mutableStateOf(0) }
    var bottom by remember { mutableStateOf(0) }
    var footer by remember { mutableStateOf(0) }
    var options by remember { mutableStateOf(false) }
    var listed by remember { mutableStateOf(false) }
    val shown = wanted || held

    LaunchedEffect(searching) { if (!searching) listed = false }
    val patience = with(LocalDensity.current) { SCROLL_BEFORE_HIDING.toPx() }
    LaunchedEffect(session, held) {
        // Nothing hides while a tool or panel is open, and nothing has moved yet when it closes.
        if (held) wanted = true
        var last = viewport.scrolled
        var run = 0f
        snapshotFlow { viewport.scrolled }.collect { scrolled ->
            val by = scrolled - last
            last = scrolled
            run = if (by > 0 == run > 0) run + by else by
            if (run > patience) wanted = held
            if (run < -patience || viewport.offset.y <= -viewport.coveredTop) wanted = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        Panes(pane, pair, onOpenUri, onCopy, Modifier.fillMaxSize(), stacked = true, Covered(top, bottom + footer)) { wanted = !wanted }
        TopEdge(shown) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().onSizeChanged { top = it.height }) {
                    val mode = slots.modeBar
                    if (searching) {
                        SearchBar(
                            state.search,
                            session.store::dispatch,
                            options,
                            { options = !options },
                            listed,
                            { listed = !listed },
                            onClosePanel,
                        )
                    } else if (mode != null) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = PHONE_BAR).padding(horizontal = Space.XSmall),
                            verticalAlignment = Alignment.CenterVertically,
                            content = mode,
                        )
                    } else {
                        PhoneTopBar(session, state, slots, onBack)
                    }
                    slots.toolRow?.invoke()
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    RepairedNote(session, state)
                }
                if (searching && listed) Hits(state.search, session.store::dispatch, Modifier.weight(1f)) { listed = false }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter)) {
            Box(Modifier.onSizeChanged { footer = it.height }) { slots.footer?.invoke() }
            // Makes room below the footer rather than sliding over it.
            AnimatedVisibility(
                shown && !searching,
                enter = expandVertically(Motion.standard(), Alignment.Top),
                exit = shrinkVertically(Motion.standard(), Alignment.Top),
            ) {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().onSizeChanged { bottom = it.height }) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        slots.tray?.let { it(true) } ?: PhoneBottomBar(session, state, slots)
                    }
                }
            }
        }
        if (state.sidebar == null) key(pane.id) { slots.sidePanel?.invoke(Modifier.fillMaxSize(), true) }
        key(pane.id) { Drawer(session, state, slots, onClosePanel) }
    }
}

/** A bar at the top that slides off the screen. */
@Composable
private fun BoxScope.TopEdge(shown: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(
    shown,
    Modifier.align(Alignment.TopCenter),
    enter = slideInVertically(Motion.standard()) { -it },
    exit = slideOutVertically(Motion.standard()) { -it },
) { Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, content = content) }

/** The contents over the pages of a phone. Choosing a page closes it. */
@Composable
private fun BoxScope.Drawer(session: ReaderSession, state: ReaderState, slots: ReaderSlots, onClose: () -> Unit) {
    val open = state.sidebar.takeIf { it != SidebarTab.Search }
    // Still there while it slides away.
    var last by remember { mutableStateOf(SidebarTab.Outline) }
    if (open != null) last = open
    AnimatedVisibility(open != null, Modifier.matchParentSize(), enter = fadeIn(Motion.standard()), exit = fadeOut(Motion.standard())) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
    }
    AnimatedVisibility(
        open != null,
        enter = slideInHorizontally(Motion.standard()) { -it },
        exit = slideOutHorizontally(Motion.standard()) { -it },
    ) {
        BoxWithConstraints {
            Sidebar(
                session,
                state,
                last,
                slots,
                {
                    session.viewport.goTo(it)
                    onClose()
                },
                onClose,
                Modifier.width((maxWidth - DRAWER_GAP).coerceAtMost(DRAWER_WIDTH)).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun RepairedNote(session: ReaderSession, state: ReaderState) {
    var read by remember(session) { mutableStateOf(false) }
    if (!state.repaired || read) return
    Banner(stringResource(Res.string.repaired), tone = Tone.Warning) { TextButton({ read = true }) { Text(stringResource(Res.string.ok)) } }
}

private val SIDEBAR_WIDTH = 300.dp

/** As tall as the bar with the title, so that the pages stay where they are. */
private val PHONE_BAR = 52.dp
private val SIDE_PANEL_WIDTH = 360.dp
private val DRAWER_WIDTH = 360.dp

/** What stays visible of the pages beside the open contents. */
private val DRAWER_GAP = 48.dp
private val SCROLL_BEFORE_HIDING = 24.dp
