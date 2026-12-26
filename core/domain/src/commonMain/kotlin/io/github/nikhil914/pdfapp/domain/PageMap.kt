package io.github.nikhil914.pdfapp.domain

/**
 * The current page order in terms of the pages the file was opened with. Bookmarks, annotations and
 * reading positions are kept against original pages and translated through this map.
 */
data class PageMap(val slots: List<Slot>) {
    sealed interface Slot {
        data class Original(val index: Int) : Slot

        /** A page that is not in the opened file, such as a blank page. */
        data class Inserted(val id: Long) : Slot
    }

    val size: Int get() = slots.size

    /** Where original page [index] is now; null after it is deleted. The first copy wins. */
    fun currentIndexOf(index: Int): Int? = slots.indexOf(Slot.Original(index)).takeIf { it >= 0 }

    fun originalIndexAt(position: Int): Int? = (slots.getOrNull(position) as? Slot.Original)?.index

    /** Moves the pages at [positions] so the first lands before the page now at [target]. */
    fun move(positions: Set<Int>, target: Int): PageMap {
        require(positions.all { it in slots.indices }) { "position out of range" }
        require(target in 0..slots.size) { "target out of range" }
        val moving = positions.sorted().map(slots::get)
        val before = slots.filterIndexed { index, _ -> index < target && index !in positions }
        val after = slots.filterIndexed { index, _ -> index >= target && index !in positions }
        return PageMap(before + moving + after)
    }

    fun delete(positions: Set<Int>): PageMap {
        require(positions.all { it in slots.indices }) { "position out of range" }
        return PageMap(slots.filterIndexed { index, _ -> index !in positions })
    }

    fun duplicate(position: Int): PageMap = insert(position + 1, slots[position])

    fun insert(position: Int, slot: Slot): PageMap {
        require(position in 0..slots.size) { "position out of range" }
        return PageMap(slots.take(position) + slot + slots.drop(position))
    }

    companion object {
        fun identity(pageCount: Int) = PageMap(List(pageCount) { Slot.Original(it) })
    }
}
