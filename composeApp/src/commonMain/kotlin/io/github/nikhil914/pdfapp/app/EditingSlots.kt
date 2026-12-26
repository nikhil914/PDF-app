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
import io.github.nikhil914.pdfapp.domain.RedactionArea
import androidx.compose.ui.Modifier
import io.github.nikhil914.pdfapp.annotator.AnnotationOverlay
import io.github.nikhil914.pdfapp.annotator.AnnotationToolbar
import io.github.nikhil914.pdfapp.annotator.Annotator
import io.github.nikhil914.pdfapp.annotator.CommentsPanel
import io.github.nikhil914.pdfapp.annotator.annotationInput
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderSlots
import io.github.nikhil914.pdfapp.security.ui.SecurityBack
import io.github.nikhil914.pdfapp.security.ui.SecurityDialogs
import io.github.nikhil914.pdfapp.security.ui.SecurityMenu
import io.github.nikhil914.pdfapp.security.ui.SecurityOverlay
import io.github.nikhil914.pdfapp.security.ui.SecurityStrip

/** The editing tools of [tab], placed into the reader. */
@Composable
internal fun editingSlots(
    tab: DocumentTab,
    session: ReaderSession,
    store: AppStore,
    actions: List<TabAction>,
    onCopy: (String) -> Unit,
    onOpenUri: (String) -> Unit,
): ReaderSlots {
    val toolbox = store.toolbox
    val annotating by toolbox.shown.collectAsState()
    val annotator = remember(tab, session) {
        Annotator(tab.editor, tab.tools, session, toolbox.formatDate, undo = { store.undo(tab) }, redo = { store.redo(tab) })
    }
    // Another tab may have changed them since this one was last on screen.
    LaunchedEffect(tab) { tab.tools.change(toolbox.settings.value) }
    val assistant = tab.assistant
    val asking = assistant?.state?.collectAsState()?.value?.visible == true
    val security by tab.security.state.collectAsState()
    // Marking areas and placing a signature need the pointer for themselves.
    val securing = security.redacting || security.placing != null
    LaunchedEffect(tab, securing) { if (securing) tab.tools.choose(null) }
    val tools by tab.tools.state.collectAsState()
    OnBack(annotating && !securing, toolbox::toggle)
    OnBack(tools.tool != null || tools.selected != null) { tab.tools.choose(null) }
    SecurityBack(tab.security)
    return ReaderSlots(
        actions = {
            IconToggleButton(
                annotating,
                {
                    toolbox.toggle()
                    tab.tools.choose(null)
                },
                enabled = !securing,
            ) { Icon(Icons.Default.Edit, "Annotation tools") }
            SecurityMenu(tab.security)
        },
        wideActions = if (assistant != null) ({ TextButton(assistant::toggle) { Text("Ask AI") } }) else null,
        menu = { close -> FileMenu(tab, store, actions, close) },
        toolRow = {
            if (annotating && !securing) AnnotationToolbar(annotator)
            SecurityRow(tab)
            SecurityDialogs(tab.security, store.files)
        },
        overlay = { AnnotationOverlay(annotator, Modifier.matchParentSize()) },
        pageOverlay = { page, mapper -> SecurityOverlay(tab.security, page, mapper) },
        canvasModifier = if (securing) Modifier else Modifier.annotationInput(annotator),
        annotations = {
            CommentsPanel(
                annotator,
                onExport = { format, text ->
                    store.exportText("${tab.name.removeSuffix(".pdf")} comments.${format.extension}", text)
                },
                onImport = { store.importText(COMMENT_FILES, annotator::import) },
            )
        },
        sidePanel = if (assistant != null && asking) {
            { modifier, coversPages -> TabAssistantPanel(assistant, tab, session, coversPages, onCopy, onOpenUri, modifier) }
        } else {
            null
        },
    )
}

private val COMMENT_FILES = listOf("xfdf", "json", "xml")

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
    if (tab.assistant != null) entry("Ask AI…", true) { it.assistant?.toggle() }
    entry("Organize pages…", editor.canEdit) { store.organizers.open(it) }
    entry("Save", editor.isModified, store::save)
    entry("Save as…", true, store::saveAs)
    for (action in actions) entry(action.label, true, action.run)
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
