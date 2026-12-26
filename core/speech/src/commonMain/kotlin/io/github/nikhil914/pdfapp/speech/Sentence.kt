package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.TextPosition

/** The text of a page with where it stands. */
class SpeechPage(val text: PageText, val geometry: PageGeometry) {
    /** Kept, because a page is looked at again for each of its neighbours. */
    internal val content by lazy(LazyThreadSafetyMode.NONE) { contentOf(this) }
}

/**
 * A sentence, or a part of a long one, as it is spoken. It may run on to the next page.
 *
 * @param places where each character of [text] stands in the document; null for one that was put in,
 * such as the space between two lines
 */
class Sentence(val text: String, private val places: List<TextPosition?>) {
    init {
        require(text.length == places.size) { "text and places differ in length" }
    }

    /** Where it begins. */
    val start: TextPosition = places.firstNotNullOf { it }

    val end: TextPosition = places.asReversed().firstNotNullOf { it }

    fun placeOf(index: Int): TextPosition? = places.getOrNull(index)

    /** The characters under [range], as stretches of the text of each page. */
    fun stretches(range: IntRange = text.indices): Map<Int, List<IntRange>> {
        val found = LinkedHashMap<Int, MutableList<IntRange>>()
        for (index in range) {
            val place = places.getOrNull(index) ?: continue
            val onPage = found.getOrPut(place.page) { ArrayList() }
            val last = onPage.lastOrNull()
            // A character that was left out, such as a line break, does not split a stretch.
            if (last != null && place.index - last.last in 1..JOINED) onPage[onPage.lastIndex] = last.first..place.index else onPage += place.index..place.index
        }
        return found
    }

    /** The word at or after [index], without the spaces and marks around it. */
    fun wordAt(index: Int): IntRange? {
        var start = index.coerceAtLeast(0)
        while (start <= text.lastIndex && !text[start].isLetterOrDigit()) start++
        if (start > text.lastIndex) return null
        // Some systems report a place inside the word.
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        while (!text[start].isLetterOrDigit()) start++
        var end = start
        while (end < text.lastIndex && !text[end + 1].isWhitespace()) end++
        while (!text[end].isLetterOrDigit()) end--
        return start..end
    }

    private companion object {
        const val JOINED = 3
    }
}
