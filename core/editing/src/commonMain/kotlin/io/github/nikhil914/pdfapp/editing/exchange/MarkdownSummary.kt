package io.github.nikhil914.pdfapp.editing.exchange

import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfDate
import io.github.nikhil914.pdfapp.domain.bounds

/** A name for the kind of annotation, as shown in lists. */
val AnnotationShape.label: String
    get() = when (this) {
        is AnnotationShape.Markup -> when (kind) {
            MarkupKind.Highlight -> "Highlight"
            MarkupKind.Underline -> "Underline"
            MarkupKind.Squiggly -> "Squiggly underline"
            MarkupKind.StrikeOut -> "Strikethrough"
        }
        is AnnotationShape.Ink -> if (highlighter) "Highlighter" else "Drawing"
        is AnnotationShape.Line -> if (startArrow || endArrow) "Arrow" else "Line"
        is AnnotationShape.Box -> when (kind) {
            BoxKind.Rectangle -> "Rectangle"
            BoxKind.Ellipse -> "Ellipse"
            BoxKind.Cloud -> "Cloud"
        }
        is AnnotationShape.TextBox -> if (callout.isEmpty()) "Text box" else "Callout"
        is AnnotationShape.Note -> "Note"
        is AnnotationShape.Stamp -> "Stamp"
        is AnnotationShape.Other -> when (subtype) {
            "FileAttachment" -> "Attached file"
            "PolyLine" -> "Connected lines"
            else -> subtype
        }
    }

/** A readable list of all comments. [markedText] gives the words under a text markup. */
fun markdownSummary(title: String, items: List<PdfAnnotation>, markedText: (PdfAnnotation) -> String?): String = buildString {
    append("# Comments on ").append(escape(title)).append("\n\n")
    append(if (items.size == 1) "1 comment" else "${items.size} comments").append('\n')
    for ((page, onPage) in items.groupBy { it.page }.toList().sortedBy { it.first }) {
        append("\n## Page ").append(page + 1).append('\n')
        for (item in onPage.sortedByDescending { it.bounds.top }) {
            val shape = item.shape
            append("\n**").append(escape(shape.label)).append("**")
            val by = listOfNotNull(
                item.author.ifBlank { null }?.let(::escape),
                item.createdAt.takeIf { it != 0L }?.let(PdfDate::readable),
            )
            if (by.isNotEmpty()) append(" (").append(by.joinToString(", ")).append(')')
            append('\n')
            markedText(item)?.takeIf { it.isNotBlank() }?.let { append('\n').append(quote(it.trim())).append('\n') }
            if (shape is AnnotationShape.Stamp) {
                append('\n').append(escape(listOf(shape.title, shape.subtitle).filter { it.isNotBlank() }.joinToString(", "))).append('\n')
            }
            if (item.contents.isNotBlank()) append('\n').append(escape(item.contents.trim())).append('\n')
            for (reply in item.replies) {
                val name = reply.author.ifBlank { "Reply" }
                append("\n- ").append(escape(name)).append(": ").append(escape(reply.text.trim()).replace("\n", "\n  ")).append('\n')
            }
        }
    }
}

private fun quote(text: String) = escape(text).lines().joinToString("\n") { "> $it" }

private fun escape(text: String): String = buildString {
    for ((index, char) in text.withIndex()) {
        val opensLine = index == 0 || text[index - 1] == '\n'
        if (char in "\\`*_[]<>" || (opensLine && char in "#+-=|~")) append('\\')
        append(char)
    }
}
