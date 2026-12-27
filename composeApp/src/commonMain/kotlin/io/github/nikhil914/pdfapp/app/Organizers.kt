package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.organizer.FileKind
import io.github.nikhil914.pdfapp.organizer.OrganizerFile
import io.github.nikhil914.pdfapp.organizer.OrganizerHost
import io.github.nikhil914.pdfapp.organizer.OrganizerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An organizer and its own copy of the document, which stays open while the tab moves on to a changed one. */
class OpenOrganizer internal constructor(
    val title: String,
    val store: OrganizerStore,
    internal val document: PdfDocumentHandle?,
    /** Opened for making the file smaller and nothing else. */
    val shrink: Boolean,
)

/** One organizer at most for each tab, and one for a new file under the null key. */
class Organizers internal constructor(
    private val engine: PdfEngine,
    private val editor: PdfPageEditor,
    private val files: Files,
    private val app: AppStore,
    private val scope: CoroutineScope,
    private val today: () -> String,
) {
    private val mutableState = MutableStateFlow(emptyMap<DocumentTab?, OpenOrganizer>())
    private val opening = HashSet<DocumentTab?>()

    val state: StateFlow<Map<DocumentTab?, OpenOrganizer>> = mutableState.asStateFlow()

    fun of(tab: DocumentTab?): OpenOrganizer? = state.value[tab]

    /**
     * Opens the organizer of [tab], or an empty one for a new file. With [first] it asks for files of
     * that kind at once, and goes away again when none are chosen.
     */
    fun open(tab: DocumentTab?, first: FileKind? = null, shrink: Boolean = false) {
        if (tab in state.value || !opening.add(tab)) return
        scope.launch {
            try {
                val document = tab?.let {
                    it.commitPending()
                    val file = it.editor.current()
                    engine.open(file.bytes, file.password)
                }
                val name = tab?.name ?: "New document"
                val store = OrganizerStore(document, name.removeSuffix(".pdf").removeSuffix(".PDF"), engine, editor, Host(tab), scope)
                mutableState.update { it + (tab to OpenOrganizer(name, store, document, shrink)) }
                if (first != null) {
                    store.insertFiles(first)
                    val state = store.state.first { it.busy == null }
                    if (state.plan.size == 0 && state.message == null) close(tab)
                }
            } catch (failure: PdfEditException) {
                app.fail(failure.message.orEmpty())
            } catch (_: PdfOpenException) {
                app.fail("The pages of this document could not be read.")
            } finally {
                opening -= tab
            }
        }
    }

    fun leave(tab: DocumentTab?) {
        scope.launch { close(tab) }
    }

    /** Writes page changes that were not applied yet into the document. False when that failed. */
    internal suspend fun commit(tab: DocumentTab): Boolean {
        val open = of(tab) ?: return true
        if (!open.store.commit()) return false
        if (open.store.state.value.finished) close(tab)
        return true
    }

    internal suspend fun close(tab: DocumentTab?) {
        val open = of(tab) ?: return
        mutableState.update { it - tab }
        open.store.close()
        open.document?.close()
    }

    private inner class Host(private val tab: DocumentTab?) : OrganizerHost {
        private val document get() = checkNotNull(tab) { "A new file has no document" }.editor

        override suspend fun current(): DocumentFile = document.current()

        override suspend fun replace(label: String, pages: PageMap?, change: suspend (DocumentFile) -> ByteArray) {
            document.state.first { it.canEdit }
            document.replace(label, pages) { DocumentFile(change(it), it.password) }
        }

        override suspend fun pick(kind: FileKind): List<OrganizerFile> = try {
            val chosen = if (kind == FileKind.Pdf) files.pickDocuments() else files.pickPictures()
            chosen.map { location -> files.read(location).let { OrganizerFile(it.name, it.bytes) } }
        } catch (failure: FileAccessException) {
            app.fail(failure.message.orEmpty())
            emptyList()
        }

        override suspend fun export(files: List<OrganizerFile>): Boolean = app.export(files.map { PdfFile(it.name, it.bytes) })

        override fun today(): String = this@Organizers.today()
    }
}
