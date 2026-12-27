package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.close_side
import io.github.nikhil914.pdfapp.reader.resources.divider
import io.github.nikhil914.pdfapp.reader.resources.page_of
import io.github.nikhil914.pdfapp.reader.resources.scroll_together
import io.github.nikhil914.pdfapp.reader.resources.show_other_here
import io.github.nikhil914.pdfapp.reader.resources.swap_sides
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** A document on screen. [id] stays the same while the file behind [session] changes. */
class ReaderPane(val id: Any, val title: String, val session: ReaderSession, val slots: ReaderSlots)

/** Two documents, or two places in one, next to each other. The bars around them act on the one in use. */
class ReaderPair(
    /** On the left, or on top on a phone. */
    val first: ReaderPane,
    val second: ReaderPane,
    val secondInUse: Boolean,
    /** How much of the room the first one has, from 0 to 1. */
    val share: Float,
    /** Both scroll together. */
    val linked: Boolean,
    /** False when the side in use can't be left just now. */
    val onUse: (second: Boolean) -> Boolean,
    val onShare: (Float) -> Unit,
    val onLink: (Boolean) -> Unit,
    val onSwap: () -> Unit,
    /** Goes back to one document, leaving out the second or the first. */
    val onClose: (second: Boolean) -> Unit,
    /** Menu entries for showing something else on a side; the last argument closes the menu. */
    val choices: @Composable (second: Boolean, close: () -> Unit) -> Unit,
) {
    val inUse: ReaderPane get() = if (secondInUse) second else first
}

/** What lies over the canvas at the top and bottom, in pixels. */
internal class Covered(val top: Int = 0, val bottom: Int = 0)

/** The document, or both with a divider that moves. [stacked] puts them above each other. */
@Composable
internal fun Panes(
    alone: ReaderPane,
    pair: ReaderPair?,
    onOpenUri: (String) -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
    covered: Covered = Covered(),
    onTap: () -> Unit = {},
) {
    if (pair != null && pair.linked) LinkedScrolling(pair.first.session.viewport, pair.second.session.viewport)
    var extent by remember { mutableIntStateOf(0) }
    val panes = if (pair == null) listOf(alone) else listOf(pair.first, pair.second)
    Layout(
        content = {
            // In a loop, so that swapping the sides moves them instead of drawing both anew.
            panes.forEachIndexed { index, pane ->
                key(pane.id) {
                    PageArea(
                        pane,
                        inUse = pair == null || pane === pair.inUse,
                        paired = pair != null,
                        named = stacked,
                        top = if (stacked && index == 1) 0 else covered.top,
                        bottom = if (stacked && pair != null && index == 0) 0 else covered.bottom,
                        onUse = { pair?.onUse?.invoke(index == 1) == true },
                        onOpenUri = onOpenUri,
                        onCopy = onCopy,
                        onTap = onTap,
                    )
                }
            }
            if (pair != null) {
                if (stacked) MiddleBar(pair, extent - covered.top - covered.bottom) else Divider(pair, extent)
            }
        },
        modifier.onSizeChanged { extent = if (stacked) it.height else it.width },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (pair == null) {
            val page = measurables.first().measure(Constraints.fixed(width, height))
            return@Layout layout(width, height) { page.place(0, 0) }
        }
        val (one, other, middle) = measurables
        if (stacked) {
            val between = MIDDLE_BAR.roundToPx()
            val room = (height - covered.top - covered.bottom - between).coerceAtLeast(0)
            val start = (covered.top + (room * within(pair.share, room.toDp())).roundToInt()).coerceAtMost((height - between).coerceAtLeast(0))
            val end = (height - start - between).coerceAtLeast(0)
            val above = one.measure(Constraints.fixed(width, start))
            val below = other.measure(Constraints.fixed(width, end))
            val bar = middle.measure(Constraints.fixed(width, between))
            layout(width, height) {
                above.place(0, 0)
                below.place(0, start + between)
                bar.place(0, start)
            }
        } else {
            val between = DIVIDER.roundToPx()
            val room = (width - between).coerceAtLeast(0)
            val start = (room * within(pair.share, room.toDp())).roundToInt()
            val left = one.measure(Constraints.fixed(start, height))
            val right = other.measure(Constraints.fixed(room - start, height))
            val grip = middle.measure(Constraints.fixed(DIVIDER_REACH.roundToPx(), height))
            layout(width, height) {
                left.placeRelative(0, 0)
                right.placeRelative(start + between, 0)
                grip.placeRelative(start + (between - grip.width) / 2, 0)
            }
        }
    }
}

/** Keeps both sides large enough to read in. */
private fun within(share: Float, room: Dp): Float {
    val least = if (room > 0.dp) LEAST / room else 1f
    return if (least >= 0.5f) 0.5f else share.coerceIn(least, 1 - least)
}

/** One document and everything drawn over it. A press anywhere in it makes it the one in use. */
@Composable
private fun PageArea(
    pane: ReaderPane,
    inUse: Boolean,
    paired: Boolean,
    named: Boolean,
    top: Int,
    bottom: Int,
    onUse: () -> Boolean,
    onOpenUri: (String) -> Unit,
    onCopy: () -> Unit,
    onTap: () -> Unit,
) {
    val session = pane.session
    val slots = pane.slots
    val state by session.store.state.collectAsState()
    val focus = remember { FocusRequester() }
    val isInUse by rememberUpdatedState(inUse)
    val use by rememberUpdatedState(onUse)
    // The press that chose this side does nothing to the bars, and gives the keyboard to what it lands on.
    var chosenByPress by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(session, top, bottom) { session.viewport.cover(top.toFloat(), bottom.toFloat()) }
    LaunchedEffect(session, state.layout) { session.viewport.changeLayout(state.layout) }
    LaunchedEffect(session, paired) { session.images.share(if (paired) 2 else 1) }
    // Not again for a new version of the document, which may arrive while a form field is typed in.
    LaunchedEffect(inUse) {
        if (inUse && !focused) focus.requestFocus()
        focused = false
    }

    val edge = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxSize()
            .then(if (paired && named) Modifier.named(pane.title, inUse) { use() } else Modifier)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    chosenByPress = !isInUse
                    if (!isInUse && use()) {
                        focused = true
                        focus.requestFocus()
                    }
                }
            }
            .drawWithContent {
                drawContent()
                if (paired && inUse) {
                    val line = 2.dp.toPx()
                    drawRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
                }
            },
    ) {
        Pages(session, state, slots, focus, onOpenUri) { if (!chosenByPress) onTap() }
        if (inUse && slots.offersSelection) SelectionBar(session, state, onCopy, slots.selectionTools)
        PageScrubber(session, state)
    }
}

private fun Modifier.named(title: String, inUse: Boolean, onUse: () -> Boolean) = semantics {
    contentDescription = title
    selected = inUse
    onClick(action = onUse)
}

/** The document itself, and what tools draw over it. */
@Composable
private fun Pages(
    session: ReaderSession,
    state: ReaderState,
    slots: ReaderSlots,
    focus: FocusRequester,
    onOpenUri: (String) -> Unit,
    onTap: () -> Unit,
) = Box(Modifier.fillMaxSize().then(slots.canvasModifier)) {
    DocumentCanvas(
        session,
        state,
        onLink = { target ->
            when (target) {
                is LinkTarget.Page -> session.viewport.goTo(target.index)
                is LinkTarget.Uri -> onOpenUri(target.value)
            }
        },
        onTap = onTap,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onKeyEvent { handleKey(it, session.viewport, session.store::dispatch) }
            .focusable(),
        overlay = {
            slots.overlay?.invoke(this)
            slots.pageOverlay?.let { PageOverlays(session, state, it) }
        },
    )
}

@Composable
private fun PageOverlays(
    session: ReaderSession,
    state: ReaderState,
    content: @Composable BoxScope.(Int, CoordinateMapper) -> Unit,
) {
    val viewport = session.viewport
    val pages by remember(session) { derivedStateOf { viewport.layout.visible(viewport.visibleRect).map { it.page } } }
    val scale = viewport.scale
    for (page in pages) {
        val geometry = state.content[page]?.geometry ?: continue
        key(page) {
            val mapper = remember(geometry, scale) { CoordinateMapper(geometry, scale) }
            Box(
                // The place is read while laying out, so scrolling does not recompose the overlay.
                Modifier.layout { measurable, constraints ->
                    val rect = viewport.layout.placement(page)?.rect
                    val placeable = measurable.measure(
                        Constraints.fixed(rect?.width?.roundToInt() ?: 0, rect?.height?.roundToInt() ?: 0),
                    )
                    // A page larger than the window would be moved to the middle of it.
                    layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height)) {
                        if (rect != null) {
                            placeable.place((rect.left - viewport.offset.x).roundToInt(), (rect.top - viewport.offset.y).roundToInt())
                        }
                    }
                },
            ) { content(page, mapper) }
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

/** The names of both documents above them. What concerns both is over the divider. */
@Composable
internal fun PairHeader(pair: ReaderPair) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth - DIVIDER
        val first = room * within(pair.share, room) - (TouchTarget * 2 - DIVIDER) / 2
        Row(verticalAlignment = Alignment.CenterVertically) {
            SideName(pair, second = false, Modifier.width(first.coerceAtLeast(0.dp)))
            LinkButton(pair)
            IconAction(AppIcons.Swap, stringResource(Res.string.swap_sides), pair.onSwap)
            SideName(pair, second = true, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SideName(pair: ReaderPair, second: Boolean, modifier: Modifier) {
    val pane = if (second) pair.second else pair.first
    val inUse = pair.secondInUse == second
    val colors = MaterialTheme.colorScheme
    val reader by pane.session.store.state.collectAsState()
    Row(
        modifier
            .height(TouchTarget)
            .background(if (inUse) colors.surface else colors.surfaceContainer)
            .drawBehind {
                if (inUse) drawRect(colors.primary, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .selectable(inUse, role = Role.Tab) { pair.onUse(second) }
                .padding(start = Space.Medium),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                pane.title,
                color = if (inUse) colors.onSurface else colors.onSurfaceVariant,
                fontWeight = if (inUse) FontWeight.Bold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                stringResource(Res.string.page_of, reader.currentPage + 1, reader.pageCount),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        ChoiceButton(pair, second)
        IconAction(AppIcons.Close, stringResource(Res.string.close_side, pane.title), { pair.onClose(second) }, tint = colors.onSurfaceVariant)
    }
}

/** Shows another document on one side. */
@Composable
private fun ChoiceButton(pair: ReaderPair, second: Boolean) {
    var open by remember { mutableStateOf(false) }
    val close = { open = false }
    Box {
        IconAction(AppIcons.ChevronDown, stringResource(Res.string.show_other_here), { open = true })
        DropdownMenu(open, close) { pair.choices(second, close) }
    }
}

@Composable
private fun LinkButton(pair: ReaderPair) = IconToggleButton(
    pair.linked,
    pair.onLink,
    Modifier.size(TouchTarget),
    colors = IconButtonDefaults.iconToggleButtonColors(
        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
) { Icon(AppIcons.Link, stringResource(Res.string.scroll_together)) }

/** Between two documents above each other: moves up and down, and has the name of the lower one. */
@Composable
private fun MiddleBar(pair: ReaderPair, extent: Int) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    val lower = pair.second.title
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize().movesDivider(pair, extent, MIDDLE_BAR, Orientation.Vertical), verticalAlignment = Alignment.CenterVertically) {
        LinkButton(pair)
        IconAction(AppIcons.Swap, stringResource(Res.string.swap_sides), pair.onSwap)
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .selectable(pair.secondInUse, role = Role.Tab) { pair.onUse(true) }
                .padding(top = Space.Small),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Handle(Modifier.size(40.dp, 4.dp))
            Text(
                lower,
                Modifier.weight(1f).wrapContentHeight(),
                color = if (pair.secondInUse) colors.onSurface else colors.onSurfaceVariant,
                fontWeight = if (pair.secondInUse) FontWeight.Bold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        ChoiceButton(pair, second = true)
        IconAction(AppIcons.Close, stringResource(Res.string.close_side, lower), { pair.onClose(true) }, tint = colors.onSurfaceVariant)
    }
}

/** Reaches over the pages a little, so that a finger finds it. */
@Composable
private fun Divider(pair: ReaderPair, extent: Int) = Box(
    Modifier
        .pointerHoverIcon(PointerIcon.Hand)
        .movesDivider(pair, extent, DIVIDER, Orientation.Horizontal),
    contentAlignment = Alignment.Center,
) {
    Box(Modifier.width(DIVIDER).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer))
    Handle(Modifier.size(4.dp, 40.dp))
}

@Composable
private fun Handle(modifier: Modifier) = Box(modifier.background(MaterialTheme.colorScheme.outline, CircleShape))

/** @param extent the room for both documents with what lies between them, in pixels */
@Composable
private fun Modifier.movesDivider(pair: ReaderPair, extent: Int, between: Dp, orientation: Orientation): Modifier {
    val latest by rememberUpdatedState(pair)
    val name = stringResource(Res.string.divider)
    // Not the share itself, which stops at its limits while the pointer goes on.
    var held by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val room = with(density) { extent - between.toPx() }.coerceAtLeast(1f)
    val shown = with(density) { within(pair.share, room.toDp()) }
    val state = rememberDraggableState { by ->
        held += by / room
        latest.onShare(with(density) { within(held, room.toDp()) })
    }
    return this
        .draggable(
            state,
            orientation,
            startDragImmediately = false,
            onDragStarted = { held = shown },
            reverseDirection = orientation == Orientation.Horizontal && LocalLayoutDirection.current == LayoutDirection.Rtl,
        )
        .semantics {
            contentDescription = name
            progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
            setProgress {
                latest.onShare(it)
                true
            }
        }
}

private val DIVIDER = 12.dp
private val DIVIDER_REACH = 36.dp
private val MIDDLE_BAR = 48.dp

/** The least width or height of one of two documents. */
private val LEAST = 160.dp
private const val KEY_STEP = 80f
