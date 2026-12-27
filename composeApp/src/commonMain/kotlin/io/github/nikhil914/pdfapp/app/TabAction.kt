package io.github.nikhil914.pdfapp.app

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.nikhil914.pdfapp.engine.DocumentFile

/** Something the platform does with an open document, such as printing it. Shown in the document's menu. */
class TabAction(val label: String, val icon: ImageVector, val run: (DocumentTab) -> Unit)

/** The document as saving would write it now. */
suspend fun DocumentTab.currentFile(): DocumentFile {
    commitPending()
    return editor.current()
}

val DocumentTab.pageCount: Int get() = session.store.state.value.pageCount
