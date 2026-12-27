package io.github.nikhil914.pdfapp.annotator

import androidx.compose.runtime.Composable
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.mark_arrow
import io.github.nikhil914.pdfapp.annotator.resources.mark_attached_file
import io.github.nikhil914.pdfapp.annotator.resources.mark_callout
import io.github.nikhil914.pdfapp.annotator.resources.mark_cloud
import io.github.nikhil914.pdfapp.annotator.resources.mark_connected_lines
import io.github.nikhil914.pdfapp.annotator.resources.mark_drawing
import io.github.nikhil914.pdfapp.annotator.resources.mark_ellipse
import io.github.nikhil914.pdfapp.annotator.resources.mark_highlight
import io.github.nikhil914.pdfapp.annotator.resources.mark_highlighter
import io.github.nikhil914.pdfapp.annotator.resources.mark_line
import io.github.nikhil914.pdfapp.annotator.resources.mark_note
import io.github.nikhil914.pdfapp.annotator.resources.mark_rectangle
import io.github.nikhil914.pdfapp.annotator.resources.mark_squiggly
import io.github.nikhil914.pdfapp.annotator.resources.mark_stamp
import io.github.nikhil914.pdfapp.annotator.resources.mark_strikethrough
import io.github.nikhil914.pdfapp.annotator.resources.mark_text_box
import io.github.nikhil914.pdfapp.annotator.resources.mark_underline
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.editing.exchange.label
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the kind of mark is called, or null when only the file has a name for it. */
internal val AnnotationShape.title: StringResource?
    get() = when (this) {
        is AnnotationShape.Markup -> when (kind) {
            MarkupKind.Highlight -> Res.string.mark_highlight
            MarkupKind.Underline -> Res.string.mark_underline
            MarkupKind.Squiggly -> Res.string.mark_squiggly
            MarkupKind.StrikeOut -> Res.string.mark_strikethrough
        }
        is AnnotationShape.Ink -> if (highlighter) Res.string.mark_highlighter else Res.string.mark_drawing
        is AnnotationShape.Line -> if (startArrow || endArrow) Res.string.mark_arrow else Res.string.mark_line
        is AnnotationShape.Box -> when (kind) {
            BoxKind.Rectangle -> Res.string.mark_rectangle
            BoxKind.Ellipse -> Res.string.mark_ellipse
            BoxKind.Cloud -> Res.string.mark_cloud
        }
        is AnnotationShape.TextBox -> if (callout.isEmpty()) Res.string.mark_text_box else Res.string.mark_callout
        is AnnotationShape.Note -> Res.string.mark_note
        is AnnotationShape.Stamp -> Res.string.mark_stamp
        is AnnotationShape.Other -> when (subtype) {
            "FileAttachment" -> Res.string.mark_attached_file
            "PolyLine" -> Res.string.mark_connected_lines
            else -> null
        }
    }

@Composable
internal fun AnnotationShape.name(): String = title?.let { stringResource(it) } ?: label
