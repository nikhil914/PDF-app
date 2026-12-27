package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.PagePlacement
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import io.github.nikhil914.pdfapp.domain.TileKey
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.domain.tilesFor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Whole-pixel position of a page on screen, so neighbouring tiles meet without a seam. */
private class PageFrame(val page: Int, val left: Int, val top: Int, val width: Int, val height: Int)

private fun PagePlacement.frame(offset: Offset) = PageFrame(
    page,
    (rect.left - offset.x).roundToInt(),
    (rect.top - offset.y).roundToInt(),
    rect.width.roundToInt().coerceAtLeast(1),
    rect.height.roundToInt().coerceAtLeast(1),
)

@Composable
internal fun DocumentCanvas(
    session: ReaderSession,
    state: ReaderState,
    onLink: (LinkTarget) -> Unit,
    /** A tap or click that met no link and had no selection to clear. */
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val viewport = session.viewport
    val images = session.images
    val density = LocalDensity.current.density
    val colors = remember(state.readingMode) { colorsFor(state.readingMode) }
    val latest by rememberUpdatedState(state)
    val followLink by rememberUpdatedState(onLink)
    val tapped by rememberUpdatedState(onTap)
    val measurer = rememberTextMeasurer()
    var overLink by remember { mutableStateOf(false) }

    DisposableEffect(session) { onDispose { images.hide() } }
    LaunchedEffect(session) {
        snapshotFlow { wanted(viewport) }.collectLatest { (tiles, pages) ->
            session.store.dispatch(ReaderAction.NeedContent(pages))
            images.show(tiles, pages)
        }
    }
    LaunchedEffect(session) {
        snapshotFlow { viewport.currentPage }.collectLatest { session.store.dispatch(ReaderAction.PageShown(it)) }
    }

    val vertical = rememberScrollableState { delta ->
        val used = -viewport.scrollBy(Offset(0f, -delta)).y
        // In single-page mode a scroll past the edge turns the page.
        if (used == 0f && viewport.options.mode == LayoutMode.SinglePage && abs(delta) > TURN_THRESHOLD) {
            if (delta < 0) viewport.nextPage() else viewport.previousPage()
        }
        used
    }
    val horizontal = rememberScrollableState { delta -> -viewport.scrollBy(Offset(-delta, 0f)).x }

    // Overlays are children, so the wheel and pinches still reach the page through them.
    Box(
        modifier
            .clipToBounds()
            .background(colors.desk)
            .onSizeChanged { viewport.resize(Size(it.width.toFloat(), it.height.toFloat()), density) }
            .pointerHoverIcon(if (overLink) PointerIcon.Hand else PointerIcon.Default)
            .pointerInput(session) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        val zooming = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                        if (event.type == PointerEventType.Scroll && zooming) {
                            viewport.zoomTo(viewport.zoom * WHEEL_ZOOM.pow(-change.scrollDelta.y), change.position)
                            event.changes.forEach { it.consume() }
                        } else if (event.type == PointerEventType.Move && change.type == PointerType.Mouse && !change.pressed) {
                            overLink = linkAt(viewport, latest, change.position) != null
                        }
                    }
                }
            }
            .pointerInput(session) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val centre = event.calculateCentroid()
                            val pinch = event.calculateZoom()
                            if (pinch != 1f && centre != Offset.Unspecified) viewport.zoomTo(viewport.zoom * pinch, centre)
                            viewport.scrollBy(-event.calculatePan())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(session) {
                var lastTapTime = 0L
                var lastTap = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val select = { selection: TextSelection? -> session.store.dispatch(ReaderAction.Select(selection)) }
                    val tap = {
                        val link = linkAt(viewport, latest, down.position)
                        val selected = latest.selection != null
                        if (selected) select(null)
                        if (link != null) followLink(link) else if (!selected) tapped()
                    }
                    if (down.type == PointerType.Mouse) {
                        if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                        val repeated = down.uptimeMillis - lastTapTime < viewConfiguration.doubleTapTimeoutMillis &&
                            (down.position - lastTap).getDistance() < viewConfiguration.touchSlop
                        lastTapTime = down.uptimeMillis
                        lastTap = down.position
                        if (repeated) {
                            select(wordAt(viewport, latest, down.position))
                            return@awaitEachGesture
                        }
                        val anchor = textAt(viewport, latest, down.position, MOUSE_REACH)
                        val dragged = trackDrag(down) { position ->
                            val focus = textAt(viewport, latest, position, DRAG_REACH)
                            if (anchor != null && focus != null) select(TextSelection(anchor, focus))
                        }
                        if (!dragged) tap()
                    } else {
                        var released: PointerInputChange? = null
                        val finished = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            released = waitForRelease(down)
                            true
                        }
                        if (finished == null) {
                            val word = wordAt(viewport, latest, down.position) ?: return@awaitEachGesture
                            select(word)
                            trackDrag(down) { position ->
                                textAt(viewport, latest, position, DRAG_REACH)?.let { select(TextSelection(word.start, it)) }
                            }
                        } else if (released != null) {
                            tap()
                        }
                    }
                }
            }
            .scrollable(vertical, Orientation.Vertical)
            .scrollable(horizontal, Orientation.Horizontal)
            .drawBehind {
                // Bitmaps arrive outside the snapshot system; this read ties drawing to them.
                images.revision
                for (placement in viewport.layout.visible(viewport.visibleRect)) {
                    val frame = placement.frame(viewport.offset)
                    drawPage(frame, session, state, colors)
                    if (images.hasFailed(frame.page)) drawFailure(frame, measurer)
                }
            },
        content = overlay,
    )
}

internal fun wanted(viewport: Viewport): Pair<List<TileKey>, List<Int>> {
    val visible = viewport.layout.visible(viewport.visibleRect)
    if (visible.isEmpty() || viewport.size == Size.Zero) return emptyList<TileKey>() to emptyList()
    val tiles = visible.flatMap { tiles(it.frame(viewport.offset), viewport.size) }
    val nearby = (visible.minOf { it.page } - 1)..(visible.maxOf { it.page } + 1)
    val onScreen = visible.map { it.page }
    return tiles to onScreen + nearby.filter { it >= 0 && it < viewport.pageCount && it !in onScreen }
}

private fun tiles(frame: PageFrame, viewport: Size): List<TileKey> = tilesFor(
    frame.page,
    frame.width,
    frame.height,
    ViewRect(
        -frame.left.toFloat(),
        -frame.top.toFloat(),
        viewport.width - frame.left,
        viewport.height - frame.top,
    ),
)

private fun DrawScope.drawPage(frame: PageFrame, session: ReaderSession, state: ReaderState, colors: ReadingColors) {
    val corner = Offset(frame.left.toFloat(), frame.top.toFloat())
    drawRect(colors.paper, corner, Size(frame.width.toFloat(), frame.height.toFloat()))
    drawBitmaps(frame, session.images, colors.filter)

    val content = state.content[frame.page] ?: return
    val mapper = CoordinateMapper(content.geometry, frame.width / content.geometry.displaySize.width)
    if (colors.keepsImages) {
        val pageArea = content.geometry.box.width * content.geometry.box.height
        for (image in content.images) {
            // A scan is one picture the size of the page; leaving it alone would undo the mode.
            if (image.width * image.height > pageArea * SCAN_COVERAGE) continue
            val rect = mapper.toView(image)
            clipRect(corner.x + rect.left, corner.y + rect.top, corner.x + rect.right, corner.y + rect.bottom) {
                drawBitmaps(frame, session.images, null)
            }
        }
    }

    fun mark(rects: List<PdfRect>, color: Color) {
        for (rect in rects) {
            val view = mapper.toView(rect)
            drawRect(color, corner + Offset(view.left, view.top), Size(view.width, view.height))
        }
    }
    for (hit in state.search.hits) {
        if (hit.page != frame.page) continue
        mark(hit.rects, if (hit === state.search.activeHit) colors.activeHit else colors.hit)
    }
    state.selection?.rangeOn(frame.page, content.text.length)?.let { mark(content.text.rects(it), colors.selection) }
}

private fun DrawScope.drawFailure(frame: PageFrame, measurer: TextMeasurer) {
    val note = measurer.measure("Page ${frame.page + 1} could not be drawn.", TextStyle(color = Color.Gray))
    drawText(
        note,
        topLeft = Offset(
            frame.left + (frame.width - note.size.width) / 2f,
            frame.top + (frame.height - note.size.height) / 2f,
        ),
    )
}

private fun DrawScope.drawBitmaps(frame: PageFrame, images: PageImages, filter: ColorFilter?) {
    val tiles = tiles(frame, size)
    val ready = tiles.mapNotNull { key -> images.tile(key)?.let { key to it } }
    if (ready.size < tiles.size) {
        images.preview(frame.page)?.let { preview ->
            drawImage(
                preview,
                dstOffset = IntOffset(frame.left, frame.top),
                dstSize = IntSize(frame.width, frame.height),
                colorFilter = filter,
                filterQuality = FilterQuality.Medium,
            )
        }
    }
    for ((key, bitmap) in ready) {
        drawImage(
            bitmap,
            dstOffset = IntOffset(frame.left + key.left, frame.top + key.top),
            dstSize = IntSize(key.width, key.height),
            colorFilter = filter,
            filterQuality = FilterQuality.None,
        )
    }
}

internal fun hitTest(viewport: Viewport, state: ReaderState, position: Offset): PageHit? {
    val point = ViewPoint(position.x + viewport.offset.x, position.y + viewport.offset.y)
    val placement = viewport.layout.visible(viewport.visibleRect).minByOrNull {
        val dx = maxOf(it.rect.left - point.x, 0f, point.x - it.rect.right)
        val dy = maxOf(it.rect.top - point.y, 0f, point.y - it.rect.bottom)
        dx * dx + dy * dy
    } ?: return null
    val content = state.content[placement.page] ?: return null
    val mapper = CoordinateMapper(content.geometry, placement.rect.width / content.geometry.displaySize.width)
    return PageHit(placement.page, content, mapper, ViewPoint(point.x - placement.rect.left, point.y - placement.rect.top))
}

private fun textAt(viewport: Viewport, state: ReaderState, position: Offset, reach: Float): TextPosition? {
    val hit = hitTest(viewport, state, position) ?: return null
    val index = hit.content.text.indexAt(hit.mapper.toPdf(hit.point), reach)
    return if (index < 0) null else TextPosition(hit.page, index)
}

private fun wordAt(viewport: Viewport, state: ReaderState, position: Offset): TextSelection? {
    val at = textAt(viewport, state, position, MOUSE_REACH) ?: return null
    val word = state.content[at.page]?.text?.wordAt(at.index) ?: return null
    return TextSelection(at.copy(index = word.first), at.copy(index = word.last))
}

private fun linkAt(viewport: Viewport, state: ReaderState, position: Offset): LinkTarget? {
    val hit = hitTest(viewport, state, position) ?: return null
    val point = hit.mapper.toPdf(hit.point)
    return hit.content.links.firstOrNull { point in it.rect }?.target
}

/** Reports positions once the pointer has moved beyond the slop. True when it did. */
private suspend fun AwaitPointerEventScope.trackDrag(down: PointerInputChange, onMove: (Offset) -> Unit): Boolean {
    var dragging = false
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return dragging
        if (!change.pressed) return dragging
        if (!dragging) dragging = (change.position - down.position).getDistance() > viewConfiguration.touchSlop / 4
        if (dragging) {
            onMove(change.position)
            change.consume()
        }
    }
}

/** The release that ends a tap, or null when the touch turned into a scroll or a pinch. */
private suspend fun AwaitPointerEventScope.waitForRelease(down: PointerInputChange): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: return null
        if (change.isConsumed || event.changes.size > 1) return null
        if (!change.pressed) return change
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return null
    }
}

private const val WHEEL_ZOOM = 1.12f
private const val TURN_THRESHOLD = 1f
private const val SCAN_COVERAGE = 0.8f
private const val MOUSE_REACH = 8f
private const val DRAG_REACH = 2_000f
