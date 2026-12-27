package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.assistant.AssistantStore
import io.github.nikhil914.pdfapp.assist.TextRecognition
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.DraftOrigin
import io.github.nikhil914.pdfapp.editing.tools.AnnotationTools
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.security.SecurityStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

data class TabState(
    val location: String,
    val name: String,
    /** What the reader shows. Replaced by a new one each time the file itself changes. */
    val session: ReaderSession,
    /** The same document at another place, while both are shown side by side. */
    val second: ReaderSession? = null,
    val saving: Boolean = false,
)

/** One open document. The tab stays the same object while its file, name and location change. */
class DocumentTab internal constructor(
    initial: TabState,
    val editor: DocumentEditor,
    val tools: AnnotationTools,
    val security: SecurityStore,
    /** Null where the app cannot read scans. */
    val recognition: TextRecognition?,
    assistant: (DocumentTab) -> AssistantStore?,
    internal var version: String?,
    /** The version of the file that is on disk, if it is a known one. Bookmarks are remembered only for that one. */
    internal var savedFile: DocumentFile?,
    /** What drafts are compared with when they are found again, and where. */
    origin: Pair<String, DraftOrigin>,
) {
    internal val origin = MutableStateFlow(origin)

    internal val mutableState = MutableStateFlow(initial)
    val state: StateFlow<TabState> = mutableState.asStateFlow()

    val location: String get() = state.value.location
    val name: String get() = state.value.name
    val session: ReaderSession get() = state.value.session

    /** Held while sessions are opened, replaced or closed. */
    internal val views = Mutex()

    val assistant: AssistantStore? = assistant(this)
    internal val spoken = SpokenTab(this)

    /** How often [editor] had forgotten its history when the file was last shown. */
    internal var seenClearedHistory = 0

    /** Runs before undo, redo, saving and closing, so that values still being typed reach [editor] first. */
    var commitPending: suspend () -> Unit = security::flush
}
