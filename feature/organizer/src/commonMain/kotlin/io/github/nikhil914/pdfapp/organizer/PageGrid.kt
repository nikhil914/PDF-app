package io.github.nikhil914.pdfapp.organizer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.Motion
import io.github.nikhil914.pdfapp.domain.PlannedPage
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.page_number
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** Pages being dragged by [held], and where they would land. */
private data class PageDrag(val ids: Set<Long>, val held: PlannedPage, val position: Offset, val target: Int)

@Composable
internal fun PageGrid(
    store: OrganizerStore,
    state: OrganizerState,
    thumbnails: Thumbnails,
    grid: LazyGridState,
    modifier: Modifier = Modifier,
) {
    val pages by rememberUpdatedState(state.plan.pages)
    val selection by rememberUpdatedState(state.selection)
    var drag by remember { mutableStateOf<PageDrag?>(null) }
    val keyboard = LocalWindowInfo.current

    LaunchedEffect(thumbnails) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.mapNotNull { pages.getOrNull(it.index) } }.collect { thumbnails.show(it) }
    }
    val scrolling by remember { derivedStateOf { drag?.let { grid.edgeSpeed(it.position) } ?: 0f } }
    LaunchedEffect(scrolling != 0f) {
        while (scrolling != 0f) {
            withFrameNanos { }
            grid.scrollBy(scrolling * AUTO_SCROLL_STEP)
            drag = drag?.let { it.copy(target = grid.targetAt(it.position, pages.size)) }
        }
    }

    Box(modifier) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CELL_WIDTH),
            state = grid,
            contentPadding = PaddingValues(PADDING),
            // While pages are held, a finger moves them and not the list.
            userScrollEnabled = drag == null,
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
            modifier = Modifier.fillMaxSize().pointerInput(store) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val held = grid.itemAt(down.position) ?: return@awaitEachGesture
                    // A finger scrolls the list, so it has to rest first. A mouse has a wheel for that.
                    val start = if (down.type == PointerType.Mouse) {
                        awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    } else {
                        awaitLongPressOrCancellation(down.id)
                    } ?: return@awaitEachGesture
                    val page = pages.getOrNull(held.index) ?: return@awaitEachGesture
                    val ids = if (page.id in selection) selection else setOf(page.id)
                    drag = PageDrag(ids, page, start.position, grid.targetAt(start.position, pages.size))
                    val dropped = follow(start.id) { drag = PageDrag(ids, page, it, grid.targetAt(it, pages.size)) }
                    val target = drag?.target
                    drag = null
                    if (dropped && target != null) store.move(ids, target)
                }
            },
        ) {
            itemsIndexed(state.plan.pages, key = { _, page -> page.id }) { index, page ->
                PageCell(
                    page = page,
                    number = index + 1,
                    selected = page.id in state.selection,
                    dragged = drag?.ids?.contains(page.id) == true,
                    thumbnails = thumbnails,
                    onClick = { if (keyboard.keyboardModifiers.isShiftPressed) store.selectTo(page.id) else store.toggle(page.id) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        drag?.let { DropMarker(it, grid, thumbnails) }
    }
}

@Composable
private fun PageCell(
    page: PlannedPage,
    number: Int,
    selected: Boolean,
    dragged: Boolean,
    thumbnails: Thumbnails,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(Res.string.page_number, number)
    val presence by animateFloatAsState(if (dragged) 0.35f else 1f, Motion.quick(), label = "presence")
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = presence
                // Smaller while it is held elsewhere, and back to its size when it lands.
                scaleX = 0.9f + 0.1f * (presence - 0.35f) / 0.65f
                scaleY = scaleX
            }
            .background(if (selected) colors.primaryContainer else colors.background, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = name
                this.selected = selected
            }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(THUMBNAIL_HEIGHT), contentAlignment = Alignment.Center) {
            Box {
                val edge = if (selected) colors.primary else colors.outlineVariant
                PageThumbnail(page, thumbnails, Modifier.border(if (selected) 2.dp else 1.dp, edge))
                if (selected) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = colors.onPrimary)
                    }
                }
            }
        }
        Text(
            "$number",
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun DropMarker(drag: PageDrag, grid: LazyGridState, thumbnails: Thumbnails) {
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val items = grid.layoutInfo.visibleItemsInfo
    val next = items.find { it.index == drag.target }
    val previous = items.find { it.index == drag.target - 1 }
    val inset = grid.inset
    val gap = with(density) { GAP.toPx() } / 2
    // At the end of a row the marker goes where the pointer is, beside either neighbour.
    val before = next != null && (previous == null || drag.position.y >= next.offset.y + inset || previous.offset.y == next.offset.y)
    val item = if (before) next else previous
    if (item != null) {
        val x = if (before) item.offset.x - gap else item.offset.x + item.size.width + gap
        val width = with(density) { 3.dp.toPx() }
        Box(
            Modifier
                .offset { IntOffset((x + inset - width / 2).roundToInt(), item.offset.y + inset) }
                .width(3.dp)
                .height(with(density) { item.size.height.toDp() })
                .background(colors.primary, RoundedCornerShape(2.dp)),
        )
    }
    // Lifted off the grid: tilted, with a shadow, just beside the pointer so that the place below stays in view.
    Box(
        Modifier
            .offset { IntOffset(drag.position.x.roundToInt() + 12, drag.position.y.roundToInt() + 12) }
            .graphicsLayer {
                rotationZ = -3f
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        Box(Modifier.size(HELD_WIDTH, HELD_HEIGHT), contentAlignment = Alignment.TopStart) {
            PageThumbnail(drag.held, thumbnails, Modifier.shadow(8.dp).border(2.dp, colors.primary))
        }
        if (drag.ids.size > 1) {
            Text(
                pageCount(drag.ids.size),
                Modifier.padding(6.dp).background(colors.primary, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                color = colors.onPrimary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** Reports where the pointer goes until it is lifted, before anything below sees it. False when it is lost. */
private suspend fun AwaitPointerEventScope.follow(pointer: PointerId, onMove: (Offset) -> Unit): Boolean {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == pointer } ?: return false
        change.consume()
        if (!change.pressed) return true
        onMove(change.position)
    }
}

/** Items are placed relative to the padding, which is the same on every side. */
private val LazyGridState.inset: Int get() = layoutInfo.beforeContentPadding

private fun LazyGridState.itemAt(position: Offset): LazyGridItemInfo? {
    val x = position.x - inset
    val y = position.y - inset
    return layoutInfo.visibleItemsInfo.find {
        x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
    }
}

/** How fast to scroll while pages are held at [position], from -1 near the top to 1 near the bottom. */
private fun LazyGridState.edgeSpeed(position: Offset): Float {
    val height = layoutInfo.viewportSize.height
    val edge = height * AUTO_SCROLL_EDGE
    val speed = when {
        edge <= 0f -> 0f
        position.y < edge -> (position.y - edge) / edge
        position.y > height - edge -> (position.y - height + edge) / edge
        else -> 0f
    }
    return speed.coerceIn(-1f, 1f)
}

/** The position between pages that is nearest to a pointer. */
private fun LazyGridState.targetAt(position: Offset, count: Int): Int {
    val x = position.x - inset
    val y = position.y - inset
    val below = layoutInfo.visibleItemsInfo.filter { y < it.offset.y + it.size.height + layoutInfo.mainAxisItemSpacing }
    val row = below.filter { it.offset.y == below.first().offset.y }
    val target = row.find { x < it.offset.x + it.size.width / 2 }?.index ?: row.lastOrNull()?.index?.plus(1)
    return (target ?: count).coerceAtMost(count)
}

private val PADDING = 16.dp
private val GAP = 16.dp
private val CELL_WIDTH = 148.dp
private val THUMBNAIL_HEIGHT = 180.dp
private val HELD_WIDTH = 96.dp
private val HELD_HEIGHT = 120.dp

/** The part of the height near the top and bottom in which holding pages scrolls. */
private const val AUTO_SCROLL_EDGE = 0.12f
private const val AUTO_SCROLL_STEP = 24f
