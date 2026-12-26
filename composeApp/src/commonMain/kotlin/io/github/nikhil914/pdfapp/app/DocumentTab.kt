package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.security.SecurityStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TabState(
    val location: String,
    val name: String,
    /** What the reader shows. Replaced by a new one each time the file itself changes. */
    val session: ReaderSession,
    val saving: Boolean = false,
)

/** One open document. The tab stays the same object while its file, name and location change. */
class DocumentTab internal constructor(
    initial: TabState,
    val editor: DocumentEditor,
    val security: SecurityStore,
    internal var version: String?,
) {
    /** The version of the file that is on disk. Bookmarks are remembered only for that one. */
    internal var savedFile = editor.state.value.file

    internal val mutableState = MutableStateFlow(initial)
    val state: StateFlow<TabState> = mutableState.asStateFlow()

    val location: String get() = state.value.location
    val name: String get() = state.value.name
    val session: ReaderSession get() = state.value.session

    /** Runs before undo, redo, saving and closing, so that values still being typed reach [editor] first. */
    var commitPending: suspend () -> Unit = security::flush
}
