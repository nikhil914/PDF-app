package io.github.nikhil914.pdfapp.scan

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppMenu
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.scan.resources.Res
import io.github.nikhil914.pdfapp.scan.resources.delete_page
import io.github.nikhil914.pdfapp.scan.resources.move_earlier
import io.github.nikhil914.pdfapp.scan.resources.move_later
import io.github.nikhil914.pdfapp.scan.resources.page
import io.github.nikhil914.pdfapp.scan.resources.page_menu
import io.github.nikhil914.pdfapp.scan.resources.photo_missing
import org.jetbrains.compose.resources.stringResource

private class HeldPage(val id: Long, val position: Offset)

/** All pages. A page that is held can be dragged to another place, and the others make room for it at once. */
@Composable
internal fun ScanGrid(store: ScanStore, pages: List<ScanPage>, modifier: Modifier = Modifier) {
    val grid = rememberLazyGridState()
    val latest by rememberUpdatedState(pages)
    var held by remember { mutableStateOf<HeldPage?>(null) }

    fun follow(position: Offset) {
        val id = held?.id ?: return
        held = HeldPage(id, position)
        val under = grid.itemAt(position)?.index ?: return
        if (latest.getOrNull(under)?.id != id) store.move(id, under)
    }

    val pull = held?.let { grid.edgePull(it.position) } ?: 0f
    LaunchedEffect(pull != 0f) {
        while (pull != 0f) {
            val now = held ?: break
            withFrameNanos { }
            grid.scrollBy(grid.edgePull(now.position) * SCROLL_STEP)
            follow(now.position)
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(CELL_WIDTH),
        modifier = modifier.pointerInput(store) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val at = grid.itemAt(down.position) ?: return@awaitEachGesture
                // A finger scrolls the list, so it has to rest first. A mouse has a wheel for that.
                val start = if (down.type == PointerType.Mouse) {
                    awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                } else {
                    awaitLongPressOrCancellation(down.id)
                } ?: return@awaitEachGesture
                held = HeldPage(latest.getOrNull(at.index)?.id ?: return@awaitEachGesture, start.position)
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == start.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        follow(change.position)
                    }
                } finally {
                    held = null
                }
            }
        },
        state = grid,
        contentPadding = PaddingValues(PADDING),
        // While a page is held, a finger moves it and not the list.
        userScrollEnabled = held == null,
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalArrangement = Arrangement.spacedBy(Space.Medium),
    ) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            PageCard(store, page, index, pages.size, isHeld = held?.id == page.id, Modifier.animateItem())
        }
    }
}

@Composable
private fun PageCard(store: ScanStore, page: ScanPage, index: Int, count: Int, isHeld: Boolean, modifier: Modifier) {
    val shape = MaterialTheme.shapes.large
    val label = stringResource(Res.string.page, index + 1)
    Column(
        modifier
            .scale(if (isHeld) 1.05f else 1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(if (isHeld) 2.dp else 1.dp, if (isHeld) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = Role.Button) { store.show(page.id) }
            .semantics { contentDescription = label },
    ) {
        Box(Modifier.fillMaxWidth().height(PICTURE_HEIGHT).padding(Space.Small, Space.Small, Space.Small, 0.dp), contentAlignment = Alignment.Center) {
            PagePicture(store, page, CARD_SIDE)
        }
        Row(Modifier.padding(start = Space.Medium), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            PageMenu(store, page, index, count)
        }
    }
}

/** What dragging does, for those who cannot drag. */
@Composable
private fun PageMenu(store: ScanStore, page: ScanPage, index: Int, count: Int) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(AppIcons.More, stringResource(Res.string.page_menu, index + 1), { open = true })
        AppMenu(open, { open = false }) {
            @Composable
            fun entry(text: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) =
                MenuEntry(text, icon, {
                    open = false
                    action()
                }, enabled)
            entry(stringResource(Res.string.move_earlier), AppIcons.ChevronLeft, index > 0) { store.move(page.id, index - 1) }
            entry(stringResource(Res.string.move_later), AppIcons.ChevronRight, index < count - 1) { store.move(page.id, index + 1) }
            entry(stringResource(Res.string.delete_page), AppIcons.Delete) { store.delete(page.id) }
        }
    }
}

internal sealed interface Picture {
    data object Loading : Picture

    data object Missing : Picture

    class Ready(val image: ImageBitmap) : Picture
}

/** The page as its filter makes it. While a change is worked out, the picture from before stays, and a smaller one stands in at first. */
@Composable
internal fun rememberPicture(store: ScanStore, page: ScanPage, maxSide: Int): State<Picture> =
    produceState<Picture>(Picture.Loading, page, maxSide) {
        if (value !is Picture.Ready) store.readyPicture(page)?.let { value = Picture.Ready(it) }
        value = store.picture(page, maxSide)?.let(Picture::Ready) ?: Picture.Missing
    }

@Composable
internal fun PagePicture(store: ScanStore, page: ScanPage, maxSide: Int, modifier: Modifier = Modifier, description: String? = null) {
    val picture by rememberPicture(store, page.unadjusted, maxSide)
    val adjusting = remember(page.brightness, page.contrast) { colorFilter(page.brightness, page.contrast) }
    when (val now = picture) {
        Picture.Loading -> Box(modifier.fillMaxSize())
        Picture.Missing -> Icon(
            AppIcons.Warning,
            stringResource(Res.string.photo_missing),
            modifier,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is Picture.Ready -> Image(
            now.image,
            description,
            modifier.aspectRatio(now.image.width.toFloat() / now.image.height).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colorFilter = adjusting,
        )
    }
}

/** Does while drawing what [adjusted] does to the picture that is saved. */
private fun colorFilter(brightness: Float, contrast: Float): ColorFilter? {
    if (brightness == 0f && contrast == 0f) return null
    val (scale, shift) = adjustment(brightness, contrast)
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, shift,
                0f, scale, 0f, 0f, shift,
                0f, 0f, scale, 0f, shift,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

private fun LazyGridState.itemAt(position: Offset): LazyGridItemInfo? {
    // Items are placed relative to the padding, which is the same on every side.
    val x = position.x - layoutInfo.beforeContentPadding
    val y = position.y - layoutInfo.beforeContentPadding
    return layoutInfo.visibleItemsInfo.find {
        x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
    }
}

/** From -1 near the top to 1 near the bottom, for scrolling while a page is held there. */
private fun LazyGridState.edgePull(position: Offset): Float {
    val height = layoutInfo.viewportSize.height.toFloat()
    val edge = height * EDGE
    return when {
        edge <= 0f -> 0f
        position.y < edge -> ((position.y - edge) / edge).coerceAtLeast(-1f)
        position.y > height - edge -> ((position.y - height + edge) / edge).coerceAtMost(1f)
        else -> 0f
    }
}

private val PADDING = 16.dp
private val CELL_WIDTH = 148.dp
private val PICTURE_HEIGHT = 190.dp
private const val CARD_SIDE = 480
private const val EDGE = 0.12f
private const val SCROLL_STEP = 24f
