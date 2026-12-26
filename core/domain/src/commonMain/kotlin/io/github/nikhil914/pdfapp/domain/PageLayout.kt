package io.github.nikhil914.pdfapp.domain

enum class LayoutMode { Continuous, SinglePage, Spread, Horizontal }

data class LayoutOptions(
    val mode: LayoutMode = LayoutMode.Continuous,
    /** In a spread, page 1 stands alone like a book cover. */
    val coverAlone: Boolean = true,
    val rightToLeft: Boolean = false,
)

data class PagePlacement(val page: Int, val rect: ViewRect)

data class DocumentLayout(val width: Float, val height: Float, val placements: List<PagePlacement>) {
    private val byPage = placements.associateBy { it.page }

    fun placement(page: Int): PagePlacement? = byPage[page]

    fun visible(viewport: ViewRect): List<PagePlacement> = placements.filter { it.rect.intersects(viewport) }

    /** The page covering most of [viewport]; -1 when the document has no pages. */
    fun dominantPage(viewport: ViewRect): Int =
        visible(viewport).maxByOrNull { placement ->
            val w = minOf(placement.rect.right, viewport.right) - maxOf(placement.rect.left, viewport.left)
            val h = minOf(placement.rect.bottom, viewport.bottom) - maxOf(placement.rect.top, viewport.top)
            w * h
        }?.page ?: placements.firstOrNull()?.page ?: -1
}

/** Pages shown together, in reading order. */
fun spreads(pageCount: Int, options: LayoutOptions): List<List<Int>> {
    if (options.mode != LayoutMode.Spread) return (0 until pageCount).map(::listOf)
    if (pageCount == 0) return emptyList()
    return if (options.coverAlone) {
        listOf(listOf(0)) + (1 until pageCount).chunked(2)
    } else {
        (0 until pageCount).chunked(2)
    }
}

/**
 * Places pages of [sizes] (displayed size in points) at [scale] pixels per point. The result is at
 * least as large as the viewport, with content centred across it.
 */
fun layoutPages(
    sizes: List<PdfPageSize>,
    options: LayoutOptions,
    scale: Float,
    gap: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    currentPage: Int = 0,
): DocumentLayout {
    if (sizes.isEmpty()) return DocumentLayout(viewportWidth, viewportHeight, emptyList())
    return when (options.mode) {
        LayoutMode.Horizontal -> layoutRow(sizes, options.rightToLeft, scale, gap, viewportWidth, viewportHeight)
        LayoutMode.SinglePage -> {
            val page = currentPage.coerceIn(sizes.indices)
            layoutColumn(sizes, listOf(listOf(page)), false, scale, gap, viewportWidth, viewportHeight)
        }
        LayoutMode.Continuous, LayoutMode.Spread ->
            layoutColumn(sizes, spreads(sizes.size, options), options.rightToLeft, scale, gap, viewportWidth, viewportHeight)
    }
}

private fun layoutColumn(
    sizes: List<PdfPageSize>,
    rows: List<List<Int>>,
    rightToLeft: Boolean,
    scale: Float,
    gap: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): DocumentLayout {
    fun rowWidth(row: List<Int>) = row.sumOf { sizes[it].width.toDouble() }.toFloat() * scale
    fun rowHeight(row: List<Int>) = row.maxOf { sizes[it].height } * scale

    val width = maxOf(viewportWidth, rows.maxOf(::rowWidth) + gap * 2)
    val contentHeight = rows.fold(gap) { sum, row -> sum + rowHeight(row) + gap }
    val height = maxOf(viewportHeight, contentHeight)
    val paired = rows.any { it.size > 1 }
    var y = gap + (height - contentHeight) / 2
    val placements = ArrayList<PagePlacement>(sizes.size)
    for (row in rows) {
        val rowHeight = rowHeight(row)
        val ordered = if (rightToLeft) row.asReversed() else row
        var x = when {
            // A lone page of a book keeps its side of the spine: the cover on the outer side.
            paired && row.size == 1 -> {
                val pageWidth = rowWidth(row)
                val leading = row.first() != 0
                if (leading != rightToLeft) width / 2 - pageWidth else width / 2
            }
            paired -> width / 2 - sizes[ordered.first()].width * scale
            else -> (width - rowWidth(row)) / 2
        }
        for (page in ordered) {
            val w = sizes[page].width * scale
            val h = sizes[page].height * scale
            val top = y + (rowHeight - h) / 2
            placements += PagePlacement(page, ViewRect(x, top, x + w, top + h))
            x += w
        }
        y += rowHeight + gap
    }
    return DocumentLayout(width, height, placements.sortedBy { it.page })
}

private fun layoutRow(
    sizes: List<PdfPageSize>,
    rightToLeft: Boolean,
    scale: Float,
    gap: Float,
    viewportWidth: Float,
    viewportHeight: Float,
): DocumentLayout {
    val contentWidth = sizes.fold(gap) { sum, size -> sum + size.width * scale + gap }
    val width = maxOf(viewportWidth, contentWidth)
    val height = maxOf(viewportHeight, sizes.maxOf { it.height } * scale + gap * 2)
    var x = gap + (width - contentWidth) / 2
    val order = if (rightToLeft) sizes.indices.reversed() else sizes.indices
    val placements = order.map { page ->
        val w = sizes[page].width * scale
        val h = sizes[page].height * scale
        val top = (height - h) / 2
        PagePlacement(page, ViewRect(x, top, x + w, top + h)).also { x += w + gap }
    }
    return DocumentLayout(width, height, placements.sortedBy { it.page })
}
