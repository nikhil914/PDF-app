package io.github.nikhil914.pdfapp.domain

data class SearchQuery(
    val text: String,
    val matchCase: Boolean = false,
    val wholeWord: Boolean = false,
    val regex: Boolean = false,
)

data class SearchHit(
    val page: Int,
    val range: IntRange,
    val rects: List<PdfRect>,
    val snippet: String,
    val snippetMatch: IntRange,
)

/** A compiled [SearchQuery]. */
class TextSearcher private constructor(private val pattern: Regex) {
    fun search(page: Int, content: PageText): List<SearchHit> =
        pattern.findAll(content.text)
            .filter { it.value.isNotEmpty() }
            .map { match -> hit(page, content, match.range) }
            .toList()

    private fun hit(page: Int, content: PageText, range: IntRange): SearchHit {
        val from = (range.first - CONTEXT).coerceAtLeast(0)
        val to = (range.last + CONTEXT).coerceAtMost(content.text.lastIndex)
        val prefix = content.text.substring(from, range.first).singleLine().trimStart()
        val match = content.text.substring(range).singleLine()
        val suffix = content.text.substring(range.last + 1, to + 1).singleLine().trimEnd()
        val lead = if (from > 0) "…" else ""
        val tail = if (to < content.text.lastIndex) "…" else ""
        val start = lead.length + prefix.length
        return SearchHit(
            page = page,
            range = range,
            rects = content.rects(range),
            snippet = lead + prefix + match + suffix + tail,
            snippetMatch = start until start + match.length,
        )
    }

    private fun String.singleLine() = replace(LineBreaks, " ")

    companion object {
        private const val CONTEXT = 40
        private val LineBreaks = Regex("\\s+")

        /** Null when the query is blank or is not a valid regular expression. */
        fun compile(query: SearchQuery): TextSearcher? {
            if (query.text.isBlank()) return null
            val source = if (query.regex) {
                query.text
            } else {
                // A phrase can wrap onto the next line of the page.
                query.text.trim().split(LineBreaks).joinToString("\\s+") { Regex.escape(it) }
            }
            val bounded = if (query.wholeWord) "(?<![\\p{L}\\p{N}_])(?:$source)(?![\\p{L}\\p{N}_])" else source
            val options = if (query.matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
            return runCatching { TextSearcher(Regex(bounded, options)) }.getOrNull()
        }
    }
}
