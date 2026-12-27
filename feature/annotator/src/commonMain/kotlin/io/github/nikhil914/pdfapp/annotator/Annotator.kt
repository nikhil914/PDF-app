package io.github.nikhil914.pdfapp.annotator

import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.format_json
import io.github.nikhil914.pdfapp.annotator.resources.format_markdown
import io.github.nikhil914.pdfapp.annotator.resources.format_xfdf
import io.github.nikhil914.pdfapp.annotator.resources.imported
import io.github.nikhil914.pdfapp.annotator.resources.left_out
import io.github.nikhil914.pdfapp.annotator.resources.nothing_new
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.frame
import io.github.nikhil914.pdfapp.domain.under
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.exchange.AnnotationJson
import io.github.nikhil914.pdfapp.editing.exchange.Xfdf
import io.github.nikhil914.pdfapp.editing.exchange.markdownSummary
import io.github.nikhil914.pdfapp.editing.exchange.readAnnotations
import io.github.nikhil914.pdfapp.editing.tools.AnnotationTools
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.ReaderSession
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

enum class CommentFormat(val label: StringResource, val extension: String) {
    Xfdf(Res.string.format_xfdf, "xfdf"),
    Json(Res.string.format_json, "json"),
    Markdown(Res.string.format_markdown, "md"),
}

/** Annotating one open document: its edits, the tools, and the reader showing it. */
class Annotator(
    val editor: DocumentEditor,
    val tools: AnnotationTools,
    val reader: ReaderSession,
    /** A moment as people here write it. */
    val formatDate: (Long) -> String,
    val undo: () -> Unit,
    val redo: () -> Unit,
) {
    /** Marks the selected text and clears the selection. */
    suspend fun markSelection(kind: MarkupKind) {
        val lines = reader.store.selectedLines()
        reader.store.dispatch(ReaderAction.Select(null))
        tools.mark(kind, lines.map { Triple(it.page, it.geometry, it.rects) })
    }

    /** Highlights the selected text in [color], which the highlight tool then uses too. */
    suspend fun highlightSelection(color: PdfColor) {
        val settings = tools.state.value.settings
        val style = settings.style(Tool.Highlight).copy(color = color)
        tools.change(settings.copy(styles = settings.styles + (Tool.Highlight to style)))
        markSelection(MarkupKind.Highlight)
    }

    /** Highlights the selected text and opens its comment. */
    suspend fun noteOnSelection() {
        val known = editor.state.value.annotations.items.mapTo(HashSet()) { it.id }
        markSelection(MarkupKind.Highlight)
        editor.state.value.annotations.items.firstOrNull { it.id !in known }?.let { tools.openComment(it.id) }
    }

    fun show(item: PdfAnnotation) {
        tools.choose(null)
        tools.select(item.id)
        val geometry = reader.store.state.value.content[item.page]?.geometry
        if (geometry == null) {
            reader.viewport.goTo(item.page)
        } else {
            reader.viewport.reveal(item.page, CoordinateMapper(geometry, reader.viewport.scale).toView(item.frame))
        }
    }

    suspend fun export(format: CommentFormat): String {
        val items = editor.state.value.annotations.items
        return when (format) {
            CommentFormat.Xfdf -> Xfdf.write(items)
            CommentFormat.Json -> AnnotationJson.write(items)
            CommentFormat.Markdown -> {
                val words = items.associate { it.id to markedText(it) }
                markdownSummary(reader.store.state.value.title, items) { words[it.id] }
            }
        }
    }

    /** What to tell the user after reading a comment file. */
    suspend fun import(text: String): String {
        val read = readAnnotations(text)
        val added = tools.import(read.items, reader.viewport.pageCount)
        val outcome = getString(if (added) Res.string.imported else Res.string.nothing_new)
        return if (read.skipped == 0) outcome else "$outcome ${getPluralString(Res.plurals.left_out, read.skipped, read.skipped)}"
    }

    suspend fun markedText(item: PdfAnnotation): String? {
        val shape = item.shape as? AnnotationShape.Markup ?: return null
        return reader.store.pageText(item.page)?.under(shape.quads)
    }
}
