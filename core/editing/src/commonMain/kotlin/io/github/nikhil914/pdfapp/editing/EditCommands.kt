package io.github.nikhil914.pdfapp.editing

import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.Command
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations

/** The document as edited so far: a file, and annotations that differ from the ones in it. */
data class EditState(
    val file: DocumentFile,
    val stored: FileAnnotations = FileAnnotations(),
    val annotations: AnnotationSet = stored.annotations,
)

/** One annotation before and after. A null [before] adds it and a null [after] deletes it. */
data class AnnotationChange(val before: PdfAnnotation?, val after: PdfAnnotation?) {
    init {
        require(before != null || after != null) { "nothing changes" }
        require(before == null || after == null || before.id == after.id) { "an annotation keeps its id" }
    }

    val id: String get() = (before ?: after)!!.id
}

/** Changes annotations. Commands with the same [mergeKey] on the same annotations become one step, as when a slider moves. */
class EditAnnotations(
    override val label: String,
    private val changes: List<AnnotationChange>,
    private val mergeKey: String? = null,
) : Command<EditState> {
    /** Where deleted annotations stood, so undo keeps the drawing order. */
    private var places: Map<String, Int> = emptyMap()

    override fun apply(state: EditState): EditState {
        val items = state.annotations.items
        places = items.withIndex().associate { (index, item) -> item.id to index }
            .filterKeys { id -> changes.any { it.id == id && it.after == null } }
        return state.copy(annotations = change(items) { it.after })
    }

    override fun revert(state: EditState): EditState {
        val items = change(state.annotations.items) { it.before }.items.toMutableList()
        val back = changes.filter { it.after == null }.mapNotNull { it.before }.sortedBy { places[it.id] ?: Int.MAX_VALUE }
        items.removeAll { item -> back.any { it.id == item.id } }
        for (item in back) items.add((places[item.id] ?: items.size).coerceAtMost(items.size), item)
        return state.copy(annotations = AnnotationSet(items))
    }

    override fun mergeWith(next: Command<EditState>): Command<EditState>? {
        if (next !is EditAnnotations || mergeKey == null || mergeKey != next.mergeKey) return null
        if (changes.map { it.id } != next.changes.map { it.id }) return null
        return EditAnnotations(label, changes.zip(next.changes) { a, b -> AnnotationChange(a.before, b.after) }, mergeKey)
    }

    private fun change(items: List<PdfAnnotation>, side: (AnnotationChange) -> PdfAnnotation?): AnnotationSet {
        val wanted = changes.associateBy { it.id }
        val known = items.mapTo(HashSet()) { it.id }
        val kept = items.mapNotNull { item -> wanted[item.id].let { if (it == null) item else side(it) } }
        return AnnotationSet(kept + changes.filter { it.id !in known }.mapNotNull(side))
    }
}

/** Swaps the whole file, for changes made to its bytes. */
internal class ReplaceFile(
    override val label: String,
    private val before: EditState,
    private val after: EditState,
    /** Where the pages of [before] went; null when they stayed. */
    val pages: PageMap?,
) : Command<EditState> {
    override val retainedBytes: Long get() = before.file.bytes.size.toLong()

    override fun apply(state: EditState) = after

    override fun revert(state: EditState) = before
}
