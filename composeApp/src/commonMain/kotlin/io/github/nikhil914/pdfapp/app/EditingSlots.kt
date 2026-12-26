package io.github.nikhil914.pdfapp.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.reader.ReaderSlots
import io.github.nikhil914.pdfapp.security.ui.SecurityDialogs
import io.github.nikhil914.pdfapp.security.ui.SecurityMenu
import io.github.nikhil914.pdfapp.security.ui.SecurityOverlay
import io.github.nikhil914.pdfapp.security.ui.SecurityStrip

/** The editing tools of [tab], placed into the reader. */
@Composable
internal fun editingSlots(tab: DocumentTab, store: AppStore): ReaderSlots = ReaderSlots(
    actions = { SecurityMenu(tab.security) },
    menu = { close -> FileMenu(tab, store, close) },
    toolRow = {
        SecurityRow(tab)
        SecurityDialogs(tab.security, store.files)
    },
    pageOverlay = { page, mapper -> SecurityOverlay(tab.security, page, mapper) },
)

/** Search results and selected text can be marked for redaction, each fitted to its lines. */
@Composable
private fun SecurityRow(tab: DocumentTab) {
    val shown by tab.state.collectAsState()
    val reader by shown.session.store.state.collectAsState()
    val found = remember(reader.search.hits) {
        reader.search.hits.flatMap { hit -> hit.rects.map { RedactionArea(hit.page, it, line = true) } }
    }
    SecurityStrip(
        tab.security,
        found = if (reader.search.running) emptyList() else found,
        foundEverywhere = reader.search.scannedPages >= reader.pageCount,
        selection = if (reader.selection == null) {
            null
        } else {
            { shown.session.store.selectedRects()?.flatMap { (page, rects) -> rects.map { RedactionArea(page, it, line = true) } } }
        },
    )
}

@Composable
private fun FileMenu(tab: DocumentTab, store: AppStore, onClose: () -> Unit) {
    val editor by tab.editor.state.collectAsState()

    @Composable
    fun entry(label: String, enabled: Boolean, action: (DocumentTab) -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        enabled = enabled,
        onClick = {
            action(tab)
            onClose()
        },
    )
    entry("Save", editor.isModified, store::save)
    entry("Save as…", true, store::saveAs)
    entry(editor.undoLabel?.let { "Undo: $it" } ?: "Undo", editor.canUndo, store::undo)
    entry(editor.redoLabel?.let { "Redo: $it" } ?: "Redo", editor.canRedo, store::redo)
}

@Composable
internal fun QuestionDialog(question: Question) {
    val name = question.tab.name
    val unsaved = question.kind == Question.Kind.UnsavedChanges
    AlertDialog(
        onDismissRequest = { question.answer(Answer.Cancel) },
        title = { Text(if (unsaved) "Save changes to $name?" else "$name has changed on disk") },
        text = {
            Text(
                if (unsaved) {
                    "Your changes are lost if you do not save them."
                } else {
                    "Another program changed this file after you opened it. Replacing it removes those changes."
                },
            )
        },
        confirmButton = {
            if (unsaved) {
                TextButton({ question.answer(Answer.Save) }) { Text("Save") }
            } else {
                TextButton({ question.answer(Answer.SaveAs) }) { Text("Save as…") }
            }
        },
        dismissButton = {
            Row {
                TextButton({ question.answer(Answer.Cancel) }) { Text("Cancel") }
                if (unsaved) {
                    TextButton({ question.answer(Answer.Discard) }) { Text("Don't save") }
                } else {
                    TextButton({ question.answer(Answer.Overwrite) }) { Text("Replace") }
                }
            }
        },
    )
}
