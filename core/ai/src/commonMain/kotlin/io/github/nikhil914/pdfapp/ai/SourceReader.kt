package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AnswerPart

/**
 * Turns marks such as [p. 12] in an answer into [AnswerPart.Source]s. An answer arrives in pieces cut
 * anywhere, so the start of a possible mark is held back until the rest of it is there. Marks for
 * pages outside [pages] are dropped, because the model was never shown those.
 */
internal class SourceReader(private val pages: Set<Int>) {
    private val held = StringBuilder()

    fun read(piece: String): List<AnswerPart> {
        held.append(piece)
        return take(final = false)
    }

    fun finish(): List<AnswerPart> = take(final = true)

    private fun take(final: Boolean): List<AnswerPart> {
        val parts = ArrayList<AnswerPart>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) parts += AnswerPart.Text(text.toString())
            text.clear()
        }
        var at = 0
        while (at < held.length) {
            val open = held.indexOf("[", at)
            if (open < 0) {
                text.append(held, at, held.length)
                at = held.length
                break
            }
            text.append(held, at, open)
            at = open
            val close = held.indexOf("]", open)
            if (close < 0 && !final && held.length - open <= LONGEST) break
            val mark = if (close < 0) null else MARK.matchEntire(held.substring(open, close + 1))
            if (mark == null) {
                text.append('[')
                at = open + 1
                continue
            }
            val named = NUMBER.findAll(mark.value).mapNotNull { it.value.toIntOrNull() }.map { it - 1 }.filter { it in pages }.distinct()
            flush()
            named.forEach { parts += AnswerPart.Source(it) }
            at = close + 1
        }
        held.deleteRange(0, at)
        flush()
        return parts
    }

    private companion object {
        const val LONGEST = 60
        val MARK = Regex("""\[\s*(?:p|pp|page|pages)\b\.?\s*\d+(?:\s*(?:,|;|-|–|and|&)\s*(?:(?:p|pp)\.?\s*)?\d+)*\s*]""", RegexOption.IGNORE_CASE)
        val NUMBER = Regex("""\d+""")
    }
}

/** The answer as the model wrote it, for sending it back as part of the conversation. */
fun List<AnswerPart>.asWritten(): String = buildString {
    for (part in this@asWritten) {
        when (part) {
            is AnswerPart.Text -> append(part.text)
            is AnswerPart.Source -> append("[p. ${part.page + 1}]")
            else -> Unit
        }
    }
}
