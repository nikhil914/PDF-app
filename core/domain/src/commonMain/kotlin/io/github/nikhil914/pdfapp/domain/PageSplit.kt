package io.github.nikhil914.pdfapp.domain

/** Pages, counted from zero, that become a file of their own. */
data class SplitPart(val name: String, val pages: List<Int>)

object PageSplit {
    /**
     * Reads ranges such as `1-3, 5, 8-`, counted from one, in the order written. An open end runs to
     * the first or last page. Null when the text is not valid for [pageCount] pages.
     */
    fun parseRanges(text: String, pageCount: Int): List<IntRange>? {
        val parts = text.split(',', ';').map(String::trim).filter(String::isNotEmpty)
        if (parts.isEmpty()) return null
        return parts.map { part ->
            val match = RANGE.matchEntire(part) ?: return null
            val (from, dash, to) = match.destructured
            if (from.isEmpty() && to.isEmpty()) return null
            val first = if (from.isEmpty()) 1 else from.toIntOrNull() ?: return null
            val last = when {
                dash.isEmpty() -> first
                to.isEmpty() -> pageCount
                else -> to.toIntOrNull() ?: return null
            }
            if (first < 1 || last > pageCount || first > last) return null
            first - 1..last - 1
        }
    }

    fun byRanges(ranges: List<IntRange>): List<SplitPart> = ranges.map { range ->
        val label = if (range.first == range.last) "page ${range.first + 1}" else "pages ${range.first + 1}-${range.last + 1}"
        SplitPart(label, range.toList())
    }

    fun every(count: Int, pageCount: Int): List<SplitPart> {
        require(count > 0) { "count must be positive" }
        return byRanges((0 until pageCount step count).map { it..minOf(it + count, pageCount) - 1 })
    }

    /** One part for each top-level entry of the table of contents, plus one for the pages before it. */
    fun byChapters(outline: List<OutlineNode>, pageCount: Int): List<SplitPart> {
        val starts = outline
            .mapNotNull { node -> node.page?.takeIf { it in 0 until pageCount }?.let { it to node.title.trim() } }
            .sortedBy { it.first }
            .distinctBy { it.first }
        if (starts.isEmpty()) return emptyList()
        val all = if (starts.first().first > 0) listOf(0 to "Front matter") + starts else starts
        return all.mapIndexed { index, (start, title) ->
            val end = all.getOrNull(index + 1)?.first ?: pageCount
            SplitPart(title.ifEmpty { "Chapter ${index + 1}" }, (start until end).toList())
        }
    }

    /** File names for [parts] that are safe on every system and differ even where case is ignored. */
    fun fileNames(base: String, parts: List<SplitPart>): List<String> {
        val used = HashSet<String>()
        return parts.map { part ->
            val stem = safeName("$base - ${part.name}")
            var name = stem
            var copy = 2
            while (!used.add(name.lowercase())) name = "$stem (${copy++})"
            "$name.pdf"
        }
    }

    private fun safeName(name: String): String =
        name.map { if (it < ' ' || it in "\\/:*?\"<>|") '_' else it }.joinToString("").take(MAX_NAME).trim(' ', '.').ifEmpty { "Document" }

    private val RANGE = Regex("""(\d*)\s*([-–]?)\s*(\d*)""")
    private const val MAX_NAME = 120
}
