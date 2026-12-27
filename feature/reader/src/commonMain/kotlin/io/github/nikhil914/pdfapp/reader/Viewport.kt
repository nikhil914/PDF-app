package io.github.nikhil914.pdfapp.reader

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.nikhil914.pdfapp.domain.DocumentLayout
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.domain.layoutPages
import io.github.nikhil914.pdfapp.domain.spreads

enum class FitMode { Width, Page }

/**
 * A place that means the same at any zoom and layout. [along] counts pages in the direction of reading, so 2.5 is
 * halfway down page 3, and [across] is where the middle of the screen is in the width, from 0 to 1.
 */
data class ReadingPlace(val along: Float, val across: Float) {
    operator fun plus(other: ReadingPlace) = ReadingPlace(along + other.along, across + other.across)

    operator fun minus(other: ReadingPlace) = ReadingPlace(along - other.along, across - other.across)
}

/** Pages that are scrolled past together, from [start] pixels on and [length] pixels long with the gap after them. */
private class PageRow(val first: Int, val count: Int, val start: Float, val length: Float)

/** Zoom and scroll position of one document. Offsets are pixels into the laid-out document. */
class Viewport(private val sizes: List<PdfPageSize>, initialPage: Int, options: LayoutOptions) {
    var options by mutableStateOf(options)
        private set
    var fit by mutableStateOf<FitMode?>(FitMode.Width)
        private set
    var size by mutableStateOf(Size.Zero)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** Bars that lie over the top and bottom of the canvas, in pixels. Every page can be scrolled clear of them. */
    var coveredTop by mutableFloatStateOf(0f)
        private set
    var coveredBottom by mutableFloatStateOf(0f)
        private set

    private val openHeight get() = (size.height - coveredTop - coveredBottom).coerceAtLeast(0f)

    private var density by mutableFloatStateOf(1f)
    private var customZoom by mutableFloatStateOf(1f)

    /** The page shown in single-page mode, and the one to return to after a layout change. */
    private var anchorPage by mutableIntStateOf(initialPage)

    val pageCount: Int get() = sizes.size

    val zoom: Float by derivedStateOf {
        val mode = fit
        if (mode == null) customZoom else fitZoom(mode)
    }

    /** Pixels per PDF point. */
    val scale: Float get() = zoom * density * POINTS_TO_DP

    val layout: DocumentLayout by derivedStateOf {
        layoutPages(sizes, this.options, scale, GAP * density, size.width, openHeight, anchorPage)
    }

    val visibleRect: ViewRect
        get() = ViewRect(offset.x, offset.y, offset.x + size.width, offset.y + size.height)

    val currentPage: Int by derivedStateOf {
        if (this.options.mode == LayoutMode.SinglePage) anchorPage else layout.dominantPage(visibleRect).coerceAtLeast(0)
    }

    fun resize(size: Size, density: Float) {
        if (size == this.size && density == this.density) return
        val first = this.size == Size.Zero
        val page = if (first) anchorPage else currentPage
        val within = if (first) 0f else fractionInto(page)
        this.size = size
        this.density = density
        restore(page, within)
    }

    /** Makes room for bars over the canvas, moving the page by what changes at the top. */
    fun cover(top: Float, bottom: Float) {
        if (top == coveredTop && bottom == coveredBottom) return
        val page = currentPage
        val within = fractionInto(page)
        val shift = top - coveredTop
        coveredTop = top
        coveredBottom = bottom
        if (fit == FitMode.Page) restore(page, within) else offset = clamp(Offset(offset.x, offset.y - shift))
    }

    /** How far the document is scrolled, from 0 to 1. */
    val progress: Float
        get() {
            if (options.mode == LayoutMode.SinglePage || options.mode == LayoutMode.Horizontal) {
                return if (pageCount < 2) 0f else currentPage / (pageCount - 1f)
            }
            val range = layout.height - openHeight
            return if (range <= 0f) 0f else ((offset.y + coveredTop) / range).coerceIn(0f, 1f)
        }

    private val rows: List<PageRow> by derivedStateOf {
        val groups = if (this.options.mode == LayoutMode.SinglePage) listOf(listOf(anchorPage)) else spreads(sizes.size, this.options)
        val rects = groups.map { pages -> pages.mapNotNull { layout.placement(it)?.rect } }
        if (rects.any { it.isEmpty() }) return@derivedStateOf emptyList()
        // The gap before a page belongs to it, because going to a page shows that gap too.
        val gap = GAP * density
        val starts = rects.map { row -> row.minOf(::startOf) - gap }
        val end = rects.lastOrNull()?.maxOf { startOf(it) + if (sideways) it.width else it.height } ?: 0f
        groups.mapIndexed { index, pages ->
            val next = starts.getOrNull(index + 1) ?: end
            PageRow(pages.first(), pages.size, starts[index], (next - starts[index]).coerceAtLeast(1f))
        }
    }

    private val sideways get() = options.mode == LayoutMode.Horizontal

    /** Where a page starts in the direction of reading. */
    private fun startOf(rect: ViewRect) = when {
        !sideways -> rect.top
        options.rightToLeft -> layout.width - rect.right
        else -> rect.left
    }

    /** What is at the start of the screen. */
    val place: ReadingPlace
        get() {
            val at = when {
                !sideways -> offset.y + coveredTop
                options.rightToLeft -> layout.width - offset.x - size.width
                else -> offset.x
            }
            val row = rows.lastOrNull { it.start <= at } ?: rows.firstOrNull() ?: return ReadingPlace(0f, 0.5f)
            val across = if (sideways) (offset.y + size.height / 2) / layout.height else (offset.x + size.width / 2) / layout.width
            // A low page in the middle of the screen starts further down.
            return ReadingPlace(row.first + (at - row.start).coerceAtLeast(0f) / row.length * row.count, if (across.isNaN()) 0.5f else across)
        }

    /** Scrolls to [place], or as near to it as the document reaches. */
    fun goTo(place: ReadingPlace) {
        if (sizes.isEmpty()) return
        if (options.mode == LayoutMode.SinglePage) anchorPage = place.along.toInt().coerceIn(sizes.indices)
        val row = rows.lastOrNull { it.first <= place.along } ?: rows.firstOrNull() ?: return
        val at = row.start + (place.along - row.first) / row.count * row.length
        offset = clamp(
            when {
                !sideways -> Offset(place.across * layout.width - size.width / 2, at - coveredTop)
                options.rightToLeft -> Offset(layout.width - at - size.width, place.across * layout.height - size.height / 2)
                else -> Offset(at, place.across * layout.height - size.height / 2)
            },
        )
    }

    /** Takes over the zoom and place of [previous], whose page there is [page] here. */
    fun continueFrom(previous: Viewport, page: Int) {
        size = previous.size
        density = previous.density
        coveredTop = previous.coveredTop
        coveredBottom = previous.coveredBottom
        fit = previous.fit
        customZoom = previous.customZoom
        val target = page.coerceIn(0, (sizes.size - 1).coerceAtLeast(0))
        anchorPage = target
        restore(target, previous.fractionInto(previous.currentPage))
        offset = clamp(Offset(previous.offset.x, offset.y))
    }

    fun changeLayout(options: LayoutOptions) {
        if (options == this.options) return
        val page = currentPage
        this.options = options
        anchorPage = page
        goTo(page)
    }

    fun fitTo(mode: FitMode) {
        val page = currentPage
        val within = fractionInto(page)
        fit = mode
        restore(page, within)
    }

    /** Zooms so that the document point under [anchor], in viewport pixels, stays there. */
    fun zoomTo(target: Float, anchor: Offset = Offset(size.width / 2, size.height / 2)) {
        val next = target.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val point = offset + anchor
        val before = layout.placements.minByOrNull { distance(it.rect, point) }
        fit = null
        customZoom = next
        if (before == null) return
        val after = layout.placement(before.page) ?: return
        // Gaps do not scale, so the anchor is kept relative to its page.
        val x = after.rect.left + (point.x - before.rect.left) / before.rect.width * after.rect.width
        val y = after.rect.top + (point.y - before.rect.top) / before.rect.height * after.rect.height
        offset = clamp(Offset(x, y) - anchor)
    }

    fun zoomIn() = zoomTo(STEPS.firstOrNull { it > zoom * 1.01f } ?: MAX_ZOOM)

    fun zoomOut() {
        if (zoom > MIN_ZOOM) zoomTo(STEPS.lastOrNull { it < zoom * 0.99f } ?: MIN_ZOOM)
    }

    /** How far the pages were scrolled down by hand. Zooming, turning the phone or going to a page does not count. */
    var scrolled by mutableFloatStateOf(0f)
        private set

    /** Scrolls by [delta] and returns how much of it was used. */
    fun scrollBy(delta: Offset): Offset {
        val before = offset
        offset = clamp(offset + delta)
        val used = offset - before
        scrolled += used.y
        return used
    }

    fun goTo(page: Int) {
        if (page !in sizes.indices) return
        anchorPage = page
        val rect = layout.placement(page)?.rect ?: return
        val gap = GAP * density
        val x = if (options.mode == LayoutMode.Horizontal) rect.left - (size.width - rect.width).coerceAtLeast(gap * 2) / 2 else centredX()
        offset = clamp(Offset(x, rect.top - gap - coveredTop))
    }

    /** Scrolls only if [target], relative to the page corner, is not comfortably in view. */
    fun reveal(page: Int, target: ViewRect) {
        if (options.mode == LayoutMode.SinglePage && page != anchorPage) goTo(page)
        val rect = layout.placement(page)?.rect ?: return
        val left = rect.left + target.left
        val top = rect.top + target.top
        val margin = MARGIN * density
        val fitsX = left >= offset.x + margin && rect.left + target.right <= offset.x + size.width - margin
        val fitsY = top >= offset.y + coveredTop + margin && rect.top + target.bottom <= offset.y + size.height - coveredBottom - margin
        if (fitsX && fitsY) return
        offset = clamp(
            Offset(
                if (fitsX) offset.x else left - size.width / 3,
                if (fitsY) offset.y else top - coveredTop - openHeight / 3,
            ),
        )
    }

    fun nextPage() = turn(1)

    fun previousPage() = turn(-1)

    private fun turn(by: Int) {
        val groups = spreads(sizes.size, options)
        val index = groups.indexOfFirst { currentPage in it }
        groups.getOrNull(index + by)?.let { goTo(it.first()) }
    }

    private fun fitZoom(mode: FitMode): Float {
        if (sizes.isEmpty() || size.width <= 0f || size.height <= 0f) return 1f
        val gap = GAP * density
        // The widest page decides, so zoom does not jump while scrolling through mixed sizes.
        val columns = if (options.mode == LayoutMode.Spread) 2 else 1
        val basis = if (options.mode == LayoutMode.SinglePage) listOf(sizes[anchorPage]) else sizes
        val width = basis.maxOf { it.width } * columns
        val height = basis.maxOf { it.height }
        val unit = density * POINTS_TO_DP
        val byWidth = (size.width - gap * 2) / (width * unit)
        val byHeight = (openHeight - gap * 2) / (height * unit)
        return (if (mode == FitMode.Width) byWidth else minOf(byWidth, byHeight)).coerceIn(MIN_FIT, MAX_ZOOM)
    }

    private fun fractionInto(page: Int): Float {
        val rect = layout.placement(page)?.rect ?: return 0f
        return if (rect.height > 0f) (offset.y + coveredTop - rect.top) / rect.height else 0f
    }

    private fun restore(page: Int, within: Float) {
        goTo(page)
        val rect = layout.placement(page)?.rect ?: return
        if (within > 0f) offset = clamp(Offset(offset.x, rect.top + within * rect.height - coveredTop))
    }

    private fun centredX() = ((layout.width - size.width) / 2).coerceAtLeast(0f)

    private fun clamp(value: Offset) = Offset(
        value.x.coerceIn(0f, (layout.width - size.width).coerceAtLeast(0f)),
        value.y.coerceIn(0f - coveredTop, (layout.height - size.height + coveredBottom).coerceAtLeast(0f - coveredTop)),
    )

    private fun distance(rect: ViewRect, point: Offset): Float {
        val dx = maxOf(rect.left - point.x, 0f, point.x - rect.right)
        val dy = maxOf(rect.top - point.y, 0f, point.y - rect.bottom)
        return dx * dx + dy * dy
    }

    companion object {
        const val MIN_ZOOM = 0.25f
        const val MAX_ZOOM = 8f

        // Large sheets on a phone need less than the smallest manual zoom to fit.
        private const val MIN_FIT = 0.02f
        private const val POINTS_TO_DP = 96f / 72f
        private const val GAP = 12f
        private const val MARGIN = 32f
        private val STEPS = listOf(0.25f, 0.33f, 0.5f, 0.67f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f, 5f, 6f, 8f)
    }
}
