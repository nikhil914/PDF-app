package io.github.nikhil914.pdfapp.domain

/**
 * The characters of a page in reading order with their boxes. Index i of [text] is box i:
 * both count UTF-16 units. A character with no box (a generated line break) has a null entry.
 */
class PageText(val text: String, private val boxes: List<PdfRect?>) {
    init {
        require(text.length == boxes.size) { "text and boxes differ in length" }
    }

    val length: Int get() = text.length

    fun box(index: Int): PdfRect? = boxes[index]

    /** The character under [point], or the nearest one within [tolerance] points; -1 when none. */
    fun indexAt(point: PdfPoint, tolerance: Float = 0f): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        boxes.forEachIndexed { index, box ->
            if (box == null) return@forEachIndexed
            if (point in box) return index
            val dx = maxOf(box.left - point.x, 0f, point.x - box.right)
            val dy = maxOf(box.bottom - point.y, 0f, point.y - box.top)
            // Lines are far apart compared with letters, so a miss sideways should stay on its line.
            val distance = dx * dx + dy * dy * LINE_BIAS
            if (dx <= tolerance && dy <= tolerance && distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    /** The word around [index], or just that character when it is not part of one. */
    fun wordAt(index: Int): IntRange {
        if (index !in text.indices || !text[index].isWordPart()) return index..index
        var start = index
        var end = index
        while (start > 0 && text[start - 1].isWordPart()) start--
        while (end < text.lastIndex && text[end + 1].isWordPart()) end++
        return start..end
    }

    /** One rectangle per line of the characters in [range]. */
    fun rects(range: IntRange): List<PdfRect> {
        val lines = ArrayList<PdfRect>()
        var current: PdfRect? = null
        for (index in range.first.coerceAtLeast(0)..range.last.coerceAtMost(text.lastIndex)) {
            val box = boxes[index] ?: continue
            if (box.width <= 0f && box.height <= 0f) continue
            val line = current
            current = if (line != null && sameLine(line, box)) {
                line.union(box)
            } else {
                line?.let(lines::add)
                box
            }
        }
        current?.let(lines::add)
        return lines
    }

    private fun sameLine(line: PdfRect, box: PdfRect): Boolean {
        val overlap = minOf(line.top, box.top) - maxOf(line.bottom, box.bottom)
        val gap = maxOf(box.left - line.right, line.left - box.right)
        val height = maxOf(line.height, box.height)
        return overlap >= minOf(line.height, box.height) * 0.5f && gap < height * MAX_GAP
    }

    private fun Char.isWordPart() = isLetterOrDigit() || this == '_' || this == '\''

    companion object {
        val Empty = PageText("", emptyList())
        private const val LINE_BIAS = 9f
        private const val MAX_GAP = 3f
    }
}

data class TextPosition(val page: Int, val index: Int) : Comparable<TextPosition> {
    override fun compareTo(other: TextPosition): Int = compareValuesBy(this, other, { it.page }, { it.index })
}

/** A selection dragged from [anchor] to [focus]; both characters are included. */
data class TextSelection(val anchor: TextPosition, val focus: TextPosition) {
    val start: TextPosition get() = minOf(anchor, focus)
    val end: TextPosition get() = maxOf(anchor, focus)
    val pages: IntRange get() = start.page..end.page

    /** The selected characters of [page], which has [length] of them; null when none. */
    fun rangeOn(page: Int, length: Int): IntRange? {
        if (page !in pages || length == 0) return null
        val from = if (page == start.page) start.index else 0
        val to = if (page == end.page) end.index else length - 1
        return if (from > to) null else from.coerceAtLeast(0)..to.coerceAtMost(length - 1)
    }
}
