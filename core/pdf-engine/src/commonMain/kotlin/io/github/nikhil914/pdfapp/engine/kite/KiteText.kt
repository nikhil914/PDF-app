package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.yuroyami.kitepdf.text.PdfStructuredText
import io.github.yuroyami.kitepdf.text.PdfTextLine
import io.github.yuroyami.kitepdf.text.PdfTextSpan
import kotlin.math.abs

/** Lines end with a break, and a visible gap between two runs becomes a space, as in the engine for desktop. */
internal fun PdfStructuredText.toPageText(): PageText {
    val text = StringBuilder()
    val boxes = ArrayList<PdfRect?>()
    fun add(letter: Char, box: PdfRect?) {
        text.append(letter)
        boxes += box
    }
    for (line in blocks.flatMap { it.lines }) {
        if (text.isNotEmpty()) add('\n', null)
        var previous: PdfTextSpan? = null
        for (span in line.spans) {
            if (previous != null && needsSpace(line, previous, span) && text.lastOrNull()?.isWhitespace() == false) add(' ', null)
            span.text.forEachIndexed { index, letter -> add(letter, if (letter.isWhitespace()) null else span.box(index)) }
            previous = span
        }
    }
    return PageText(text.toString(), boxes)
}

private fun needsSpace(line: PdfTextLine, before: PdfTextSpan, after: PdfTextSpan): Boolean {
    if (after.text.firstOrNull()?.isWhitespace() != false) return false
    val down = line.bounds.height > line.bounds.width && abs(before.origin.first - after.origin.first) < before.fontSize / 2
    val gap = if (down) before.bounds.bottom - after.bounds.top else after.bounds.left - before.bounds.right
    return gap > maxOf(MIN_GAP, before.fontSize * GAP)
}

/** Boxes come per run. Its edge points tell where each letter starts along the baseline. */
private fun PdfTextSpan.box(index: Int): PdfRect {
    val whole = bounds.normalized().toRect()
    val edges = charEdgePoints?.takeIf { it.size == text.length + 1 }
    if (edges == null) {
        val step = whole.width / text.length
        return whole.copy(left = whole.left + step * index, right = whole.left + step * (index + 1))
    }
    val (startX, startY) = edges[index]
    val (endX, endY) = edges[index + 1]
    return if (abs(endX - startX) >= abs(endY - startY)) {
        whole.copy(left = minOf(startX, endX).toFloat(), right = maxOf(startX, endX).toFloat())
    } else {
        whole.copy(bottom = minOf(startY, endY).toFloat(), top = maxOf(startY, endY).toFloat())
    }
}

private const val MIN_GAP = 1.0
private const val GAP = 0.2
