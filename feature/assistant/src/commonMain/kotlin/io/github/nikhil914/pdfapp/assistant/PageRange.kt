package io.github.nikhil914.pdfapp.assistant

/** Reads "7" or "3-12", counted from one, as page positions. Null when it is not a range of the document. */
internal fun pageRange(text: String, pageCount: Int): IntRange? {
    val numbers = text.split('-', '–').map { it.trim().toIntOrNull() ?: return null }
    if (numbers.size > 2) return null
    val first = numbers.first()
    val last = numbers.last()
    return if (first in 1..last && last <= pageCount) first - 1..last - 1 else null
}
