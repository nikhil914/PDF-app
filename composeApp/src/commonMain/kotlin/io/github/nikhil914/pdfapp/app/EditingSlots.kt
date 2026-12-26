package io.github.nikhil914.pdfapp.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.nikhil914.pdfapp.reader.ReaderSlots

/** The editing tools of [tab], placed into the reader. */
@Composable
internal fun editingSlots(tab: DocumentTab, store: AppStore, actions: List<TabAction>): ReaderSlots = ReaderSlots(
    menu = { close -> FileMenu(tab, store, actions, close) },
)

@Composable
private fun FileMenu(tab: DocumentTab, store: AppStore, actions: List<TabAction>, onClose: () -> Unit) {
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
    for (action in actions) entry(action.label, true, action.run)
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
