package io.github.nikhil914.pdfapp.editing

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.Command
import io.github.nikhil914.pdfapp.domain.CommandStack
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfEditException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How the pages of the previous file map to those of the current one. */
class PageShift(private val pages: PageMap?, private val forward: Boolean) {
    /** Where [page] of the previous file is now; null when it is gone. */
    fun follow(page: Int): Int? = when {
        pages == null -> page
        forward -> pages.currentIndexOf(page)
        else -> pages.originalIndexAt(page)
    }
}

data class EditorState(
    /** The file to show. A new object means the document must be opened again. */
    val file: DocumentFile,
    val annotations: AnnotationSet = AnnotationSet(),
    /** The annotations inside [file]. */
    val stored: FileAnnotations = FileAnnotations(),
    /** False until the annotations of [file] have been read; nothing can be edited before. */
    val ready: Boolean = false,
    /** A longer change is being made; edits are refused until it ends. */
    val busy: Boolean = false,
    val undoLabel: String? = null,
    val redoLabel: String? = null,
    val isModified: Boolean = false,
    /** Set when [file] took the place of another one. */
    val shift: PageShift? = null,
    /** Counts the times earlier versions had to be forgotten. */
    val clearedHistory: Int = 0,
) {
    val canUndo: Boolean get() = undoLabel != null
    val canRedo: Boolean get() = redoLabel != null
    val canEdit: Boolean get() = ready && !busy
    val canAnnotate: Boolean get() = canEdit && stored.refusal == null
    val changes: AnnotationChanges get() = annotations.changesFrom(stored.annotations)
}

/**
 * The edits made to one open document and their history. Used from one thread, the UI's.
 *
 * Annotations are kept beside the file and written into it only by [current]. Every other change
 * goes through [replace], which swaps the file as a single undo step.
 */
class DocumentEditor(
    file: DocumentFile,
    private val annotator: PdfAnnotator,
    /** Memory that earlier versions of the file may hold for undo. */
    historyBytes: Long = 512L shl 20,
    /** False when [file] is not what is stored on disk, such as a restored draft. */
    saved: Boolean = true,
) {
    private val budget = historyBytes
    private val lock = Mutex()
    private var history = CommandStack(EditState(file), byteLimit = budget, saved = saved)
    private val mutableState = MutableStateFlow(EditorState(file, isModified = !saved))

    val state: StateFlow<EditorState> = mutableState.asStateFlow()

    /** Reads the annotations of the file. When that fails the document stays open for reading. */
    suspend fun load() = lock.withLock {
        if (state.value.ready) return@withLock
        val stored = try {
            annotator.read(history.state.file)
        } catch (failure: PdfEditException) {
            FileAnnotations(refusal = failure.message)
        }
        history = CommandStack(EditState(history.state.file, stored), byteLimit = budget, saved = !state.value.isModified)
        publish { it.copy(ready = true) }
    }

    /** Applies [command] and returns true, or returns false while the document cannot be edited. */
    fun execute(command: Command<EditState>): Boolean {
        if (!state.value.canEdit) return false
        history = history.execute(command)
        publish()
        return true
    }

    /** Brings the annotations of [draft] back as one undoable step. False when nothing of them could be placed. */
    fun restore(draft: RestoredDraft, pageCount: Int): Boolean {
        val before = state.value.annotations
        // Changes to annotations of another version of the file could land on the wrong ones.
        val changes = if (draft.bytes == null && draft.originChanged) AnnotationChanges(added = draft.changes.added) else draft.changes
        val after = changes.applyTo(before)
        val ids = (before.items + after.items).map { it.id }.distinct()
        val differing = ids.map { AnnotationChange(before[it], after[it]) }
            .filter { it.before != it.after && (it.after == null || it.after.page in 0 until pageCount) }
        return differing.isNotEmpty() && execute(EditAnnotations("Restore unsaved changes", differing))
    }

    fun undo() {
        if (!state.value.canEdit || !history.canUndo) return
        move(history.undo(), history.lastDone, forward = false)
    }

    fun redo() {
        if (!state.value.canEdit || !history.canRedo) return
        move(history.redo(), history.nextUndone, forward = true)
    }

    private fun move(next: CommandStack<EditState>, command: Command<EditState>?, forward: Boolean) {
        history = next
        if (command is ReplaceFile) {
            publish { it.copy(shift = PageShift(command.pages, forward)) }
        } else {
            publish()
        }
    }

    /**
     * The document as it is now, with unsaved annotations written in. Without any, this is the open
     * file itself, byte for byte.
     *
     * @throws PdfEditException when the file cannot be changed
     */
    suspend fun current(): DocumentFile = written(history.state)

    private suspend fun written(state: EditState): DocumentFile {
        val changes = state.annotations.changesFrom(state.stored.annotations)
        return if (changes.isEmpty) state.file else annotator.write(state.file, changes)
    }

    /**
     * Makes one undoable change to the file itself. [change] receives [current] and returns the new
     * file; if it throws, nothing has changed.
     *
     * @param pages where the pages went, when their number or order changed
     * @param clearsHistory forgets every earlier version and any saved draft, for changes that are
     * meant to remove something for good
     */
    suspend fun replace(
        label: String,
        pages: PageMap? = null,
        clearsHistory: Boolean = false,
        change: suspend (DocumentFile) -> DocumentFile,
    ) = lock.withLock {
        check(state.value.ready) { "The document is still loading" }
        mutableState.value = state.value.copy(busy = true)
        try {
            val before = history.state
            val file = change(written(before))
            val after = EditState(file, annotator.read(file))
            if (clearsHistory) {
                history = CommandStack(after, byteLimit = budget, saved = false)
                publish { it.copy(shift = PageShift(pages, true), clearedHistory = it.clearedHistory + 1) }
            } else {
                history = history.execute(ReplaceFile(label, before, after, pages))
                publish { it.copy(shift = PageShift(pages, true)) }
            }
        } finally {
            mutableState.value = state.value.copy(busy = false)
        }
    }

    /** Call once [version], a state seen before writing, is safely on disk. */
    fun markSaved(version: EditorState = state.value) {
        // An edit made while the file was being written is still unsaved.
        if (version.file !== history.state.file || version.annotations != history.state.annotations) return
        history = history.markSaved()
        publish()
    }

    private fun publish(also: (EditorState) -> EditorState = { it }) {
        val current = history.state
        mutableState.value = also(
            state.value.copy(
                file = current.file,
                annotations = current.annotations,
                stored = current.stored,
                undoLabel = history.undoLabel,
                redoLabel = history.redoLabel,
                isModified = history.isModified,
            ),
        )
    }
}
