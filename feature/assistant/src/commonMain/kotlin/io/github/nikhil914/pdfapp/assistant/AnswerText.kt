package io.github.nikhil914.pdfapp.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import io.github.nikhil914.pdfapp.assist.AnswerPart

/**
 * The answer with its page numbers as links. Of the marks models like to use, bold and lists are
 * shown and headings become bold. Web links stay plain text, so an answer cannot lead anywhere else.
 */
internal fun answerText(parts: List<AnswerPart>, linkColor: Color, onPage: (Int) -> Unit): AnnotatedString = buildAnnotatedString {
    var bold = false
    for (part in parts) {
        when (part) {
            is AnswerPart.Text -> {
                val lines = part.text.split('\n')
                lines.forEachIndexed { index, raw ->
                    if (index > 0) append('\n')
                    val startsLine = index > 0 || length == 0
                    val line = if (startsLine) raw.replace(BULLET, "$1• ") else raw
                    val heading = startsLine && HEADING.containsMatchIn(line)
                    line.replace(HEADING, "").split("**").forEachIndexed { piece, words ->
                        if (piece > 0) bold = !bold
                        if (bold || heading) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words) } else append(words)
                    }
                    // A mark left open must not make the rest of the answer bold.
                    if (index < lines.lastIndex) bold = false
                }
            }
            is AnswerPart.Source -> {
                if (length > 0 && !toAnnotatedString().last().isWhitespace()) append(' ')
                val link = LinkAnnotation.Clickable("page", TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium))) {
                    onPage(part.page)
                }
                withLink(link) { append("p.\u00A0${part.page + 1}") }
            }
            else -> Unit
        }
    }
}

/** For copying: what is on screen, without formatting. */
internal fun plainText(parts: List<AnswerPart>): String = answerText(parts, Color.Unspecified) {}.text.trim()

private val BULLET = Regex("""^(\s*)[-*]\s+""")
private val HEADING = Regex("""^#{1,6}\s+""")
