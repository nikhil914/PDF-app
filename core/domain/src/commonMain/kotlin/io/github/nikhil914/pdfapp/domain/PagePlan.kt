package io.github.nikhil914.pdfapp.domain

import kotlin.jvm.JvmInline

/** One of the files a [PagePlan] takes pages from. */
@JvmInline
value class SourceId(val value: Int) {
    companion object {
        /** The document being organized. */
        val Open = SourceId(0)
    }
}

enum class PagePattern { Blank, Lined, Grid }

sealed interface PageOrigin {
    data class FromFile(val source: SourceId, val index: Int) : PageOrigin

    data class Blank(val pattern: PagePattern) : PageOrigin

    /** A picture file, fitted to the page. */
    data class Picture(val source: SourceId) : PageOrigin
}

/** Distances from the edges of a page as shown, in points. */
data class PageMargins(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val isEmpty: Boolean get() = left <= 0f && top <= 0f && right <= 0f && bottom <= 0f

    /** The same edges after the page is turned clockwise by [quarterTurns]. */
    fun turned(quarterTurns: Int): PageMargins = when (quarterTurns.mod(4)) {
        1 -> PageMargins(left = bottom, top = left, right = top, bottom = right)
        2 -> PageMargins(left = right, top = bottom, right = left, bottom = top)
        3 -> PageMargins(left = top, top = right, right = bottom, bottom = left)
        else -> this
    }

    /** Whether at least [MIN_VISIBLE] points of a page of [size] stay visible each way. */
    fun fits(size: PdfPageSize): Boolean =
        minOf(left, top, right, bottom) >= 0f &&
            size.width - left - right >= MIN_VISIBLE &&
            size.height - top - bottom >= MIN_VISIBLE

    companion object {
        const val MIN_VISIBLE = 36f
    }
}

/**
 * A page of the document to be written. [size] and [crop] describe the page as its file shows it;
 * [quarterTurns] is applied on top, clockwise.
 */
data class PlannedPage(
    val id: Long,
    val origin: PageOrigin,
    val size: PdfPageSize,
    val quarterTurns: Int = 0,
    val crop: PageMargins = PageMargins(),
) {
    val displaySize: PdfPageSize
        get() {
            val width = size.width - crop.left - crop.right
            val height = size.height - crop.top - crop.bottom
            return if (quarterTurns % 2 == 0) PdfPageSize(width, height) else PdfPageSize(height, width)
        }
}

/** The pages a document will have, in order. Ids stay with their page and are never used twice. */
data class PagePlan(val pages: List<PlannedPage>, private val nextId: Long) {
    val size: Int get() = pages.size

    fun move(ids: Set<Long>, target: Int): PagePlan {
        require(target in 0..pages.size) { "target out of range" }
        val moving = pages.filter { it.id in ids }
        val before = pages.take(target).filter { it.id !in ids }
        val after = pages.drop(target).filter { it.id !in ids }
        return copy(pages = before + moving + after)
    }

    fun delete(ids: Set<Long>): PagePlan = copy(pages = pages.filter { it.id !in ids })

    /** Puts a copy of each page right after it. */
    fun duplicate(ids: Set<Long>): PagePlan {
        var next = nextId
        val all = pages.flatMap { if (it.id in ids) listOf(it, it.copy(id = next++)) else listOf(it) }
        return PagePlan(all, next)
    }

    fun rotate(ids: Set<Long>, quarterTurns: Int): PagePlan =
        change(ids) { it.copy(quarterTurns = (it.quarterTurns + quarterTurns).mod(4)) }

    /** Crops by [margins] of the page as it is turned now, measured from its uncropped edges. */
    fun crop(ids: Set<Long>, margins: PageMargins): PagePlan = change(ids) { page ->
        val unturned = margins.turned(-page.quarterTurns)
        if (unturned.fits(page.size)) page.copy(crop = unturned) else page
    }

    fun insert(position: Int, added: List<NewPage>): PagePlan {
        require(position in 0..pages.size) { "position out of range" }
        val new = added.mapIndexed { index, page -> PlannedPage(nextId + index, page.origin, page.size) }
        return PagePlan(pages.take(position) + new + pages.drop(position), nextId + added.size)
    }

    fun keepOnly(ids: Set<Long>): PagePlan = copy(pages = pages.filter { it.id in ids })

    /** Where the pages of the open document end up. */
    fun toPageMap(): PageMap = PageMap(
        pages.map { page ->
            val origin = page.origin
            if (origin is PageOrigin.FromFile && origin.source == SourceId.Open) {
                PageMap.Slot.Original(origin.index)
            } else {
                PageMap.Slot.Inserted(page.id)
            }
        },
    )

    private fun change(ids: Set<Long>, edit: (PlannedPage) -> PlannedPage) =
        copy(pages = pages.map { if (it.id in ids) edit(it) else it })

    companion object {
        val Empty = PagePlan(emptyList(), 0)

        fun of(sizes: List<PdfPageSize>, source: SourceId = SourceId.Open): PagePlan =
            Empty.insert(0, sizes.mapIndexed { index, size -> NewPage(PageOrigin.FromFile(source, index), size) })
    }
}

data class NewPage(val origin: PageOrigin, val size: PdfPageSize)

/** A step in the organizer's history. */
class PlanChange(override val label: String, private val before: PagePlan, private val after: PagePlan) : Command<PagePlan> {
    override fun apply(state: PagePlan): PagePlan = after

    override fun revert(state: PagePlan): PagePlan = before
}
