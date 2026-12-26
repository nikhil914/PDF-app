package io.github.nikhil914.pdfapp.editing.tools

import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.editing.EditorState

/** What has to be drawn over the pages because the open file does not show it that way. */
data class Overlay(
    val items: Map<Int, List<PdfAnnotation>> = emptyMap(),
    /** Positions in each page's annotation list that the engine must leave out. */
    val hidden: Map<Int, Set<Int>> = emptyMap(),
)

fun overlay(editor: EditorState, tools: ToolState): Overlay {
    val stored = editor.stored.annotations
    val inFile = stored.items.associateBy { it.id }
    val drawn = ArrayList<PdfAnnotation>()
    val shownByFile = HashSet<String>()
    for (item in editor.annotations.items) {
        val current = if (item.id in tools.changing) tools.changing[item.id] ?: continue else item
        if (inFile[item.id]?.looksLike(current) == true) shownByFile += item.id else drawn += current
    }
    tools.drawing?.let(drawn::add)
    tools.textRequest?.takeIf { it.isNew }?.let { drawn += it.annotation }
    val hidden = stored.items.filter { it.id !in shownByFile }.groupBy { it.page }
        .mapValues { (_, items) -> items.flatMapTo(HashSet()) { editor.stored.positions[it.id].orEmpty() } }
    return Overlay(drawn.groupBy { it.page }, hidden)
}
