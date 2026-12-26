package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.nikhil914.pdfapp.annotator.AnnotationOverlay
import io.github.nikhil914.pdfapp.annotator.AnnotationToolbar
import io.github.nikhil914.pdfapp.annotator.Annotator
import io.github.nikhil914.pdfapp.annotator.CommentsPanel
import io.github.nikhil914.pdfapp.annotator.annotationInput
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderSlots

/** The editing tools of [tab], placed into the reader. */
@Composable
internal fun editingSlots(tab: DocumentTab, session: ReaderSession, store: AppStore): ReaderSlots {
    val toolbox = store.toolbox
    val annotating by toolbox.shown.collectAsState()
    val annotator = remember(tab, session) {
        Annotator(tab.editor, tab.tools, session, toolbox.formatDate, undo = { store.undo(tab) }, redo = { store.redo(tab) })
    }
    // Another tab may have changed them since this one was last on screen.
    LaunchedEffect(tab) { tab.tools.change(toolbox.settings.value) }
    return ReaderSlots(
        actions = {
            IconToggleButton(
                annotating,
                {
                    toolbox.toggle()
                    tab.tools.choose(null)
                },
            ) { Icon(Icons.Default.Edit, "Annotation tools") }
        },
        menu = { close -> FileMenu(tab, store, close) },
        toolRow = { if (annotating) AnnotationToolbar(annotator) },
        overlay = { AnnotationOverlay(annotator, Modifier.matchParentSize()) },
        canvasModifier = Modifier.annotationInput(annotator),
        annotations = {
            CommentsPanel(
                annotator,
                onExport = { format, text ->
                    store.exportText("${tab.name.removeSuffix(".pdf")} comments.${format.extension}", text)
                },
                onImport = { store.importText(COMMENT_FILES, annotator::import) },
            )
        },
    )
}

private val COMMENT_FILES = listOf("xfdf", "json", "xml")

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
    val name = question.name
    if (question.kind == Question.Kind.FoundDraft || question.kind == Question.Kind.FoundOldDraft) return DraftDialog(question)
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

@Composable
private fun DraftDialog(question: Question) {
    val outdated = question.kind == Question.Kind.FoundOldDraft
    AlertDialog(
        onDismissRequest = { question.answer(Answer.Cancel) },
        title = { Text("Restore unsaved changes to ${question.name}?") },
        text = {
            Text(
                "The app stopped before your last changes were saved." + if (outdated) {
                    " The file has been changed since then, so some of them may no longer fit."
                } else {
                    ""
                },
            )
        },
        confirmButton = { TextButton({ question.answer(Answer.Restore) }) { Text("Restore") } },
        dismissButton = { TextButton({ question.answer(Answer.Discard) }) { Text("Delete them") } },
    )
}
