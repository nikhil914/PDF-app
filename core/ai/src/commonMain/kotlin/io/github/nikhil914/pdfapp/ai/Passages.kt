package io.github.nikhil914.pdfapp.ai

import kotlin.math.ln

/** A page's text, or a piece of a page too long to send whole. */
internal class Passage(val page: Int, val text: String) {
    val tokens: Int = estimateTokens(text) + FRAME

    private companion object {
        /** The marks around it. */
        const val FRAME = 10
    }
}

/** On the high side for most writing. Services count differently, and only they know exactly. */
internal fun estimateTokens(text: String): Int {
    var plain = 0
    var other = 0
    for (char in text) if (char.code < 0x250) plain++ else other++
    return plain / 3 + other + 1
}

/** Cuts [text] into pieces of about [limit] tokens at most, between lines or words where it can. */
internal fun split(page: Int, text: String, limit: Int): List<Passage> {
    if (text.isBlank()) return emptyList()
    val whole = Passage(page, text)
    if (whole.tokens <= limit || text.length < 2) return listOf(whole)
    val middle = text.length / 2
    val reach = text.length / 4
    val near = (middle downTo middle - reach)
    var cut = near.firstOrNull { it > 0 && text[it] == '\n' } ?: near.firstOrNull { it > 0 && text[it].isWhitespace() } ?: middle
    if (text[cut].isLowSurrogate() && cut > 1) cut--
    return split(page, text.substring(0, cut), limit) + split(page, text.substring(cut), limit)
}

/** Fills groups in order, each up to [limit] tokens. */
internal fun <T> List<T>.grouped(limit: Int, tokens: (T) -> Int): List<List<T>> {
    val groups = ArrayList<MutableList<T>>()
    var used = 0
    for (item in this) {
        val size = tokens(item)
        if (groups.isEmpty() || used + size > limit) {
            groups += mutableListOf(item)
            used = size
        } else {
            groups.last() += item
            used += size
        }
    }
    return groups
}

/**
 * The passages most likely to answer [question] that fit into [limit] tokens, in reading order. Those
 * of [currentPage] come first, then those that share rare words with the question (BM25), then the
 * beginning of the document. All of it happens on the device.
 */
internal fun pick(passages: List<Passage>, question: String, currentPage: Int?, limit: Int): List<Passage> {
    val wanted = words(question).toSet()
    val counts = passages.map { passage -> words(passage.text).groupingBy { it }.eachCount() }
    val lengths = counts.map { it.values.sum() }
    val average = lengths.average().coerceAtLeast(1.0)
    val spread = wanted.associateWith { word -> counts.count { word in it } }
    val scores = passages.indices.map { index ->
        wanted.sumOf { word ->
            val count = counts[index][word] ?: 0
            val pages = spread.getValue(word)
            val rarity = ln(1 + (passages.size - pages + 0.5) / (pages + 0.5))
            rarity * count * 2.2 / (count + 1.2 * (0.25 + 0.75 * lengths[index] / average))
        }
    }
    val order = passages.indices.sortedWith(
        compareByDescending<Int> { passages[it].page == currentPage }.thenByDescending { scores[it] }.thenBy { it },
    )
    var used = 0
    val chosen = order.filter { index ->
        val fits = used + passages[index].tokens <= limit
        if (fits) used += passages[index].tokens
        fits
    }
    return chosen.sorted().map(passages::get)
}

/** Lower-case words, and pairs of letters for scripts written without spaces. */
private fun words(text: String): List<String> {
    val found = ArrayList<String>()
    val word = StringBuilder()
    fun finish() {
        if (word.length > 1) found += stem(word.toString())
        word.clear()
    }
    var previous: Char? = null
    for (char in text.lowercase()) {
        if (char.isUnspaced()) {
            finish()
            previous?.let { found += "$it$char" }
            previous = char
        } else {
            previous = null
            if (char.isLetterOrDigit()) word.append(char) else finish()
        }
    }
    finish()
    return found
}

/** Brings "readings" and "reading" together, which is as much grammar as matching needs. */
private fun stem(word: String): String = if (word.length > 3 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word

/** Han, kana and Thai. */
private fun Char.isUnspaced() = code in 0x3040..0x30FF || code in 0x3400..0x9FFF || code in 0x0E00..0x0E7F
