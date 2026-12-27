package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import io.github.nikhil914.pdfapp.annotator.AnnotationOverlay
import io.github.nikhil914.pdfapp.annotator.Annotator
import io.github.nikhil914.pdfapp.annotator.CommentsPanel
import io.github.nikhil914.pdfapp.annotator.MarkUpBar
import io.github.nikhil914.pdfapp.annotator.MarkUpTray
import io.github.nikhil914.pdfapp.annotator.SelectionTools
import io.github.nikhil914.pdfapp.annotator.annotationInput
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.ask_ai
import io.github.nikhil914.pdfapp.app.resources.ask_ai_menu
import io.github.nikhil914.pdfapp.app.resources.close_document
import io.github.nikhil914.pdfapp.app.resources.leave_side_by_side
import io.github.nikhil914.pdfapp.app.resources.mark_up
import io.github.nikhil914.pdfapp.app.resources.not_saved
import io.github.nikhil914.pdfapp.app.resources.pages
import io.github.nikhil914.pdfapp.app.resources.protect_menu
import io.github.nikhil914.pdfapp.app.resources.read_aloud
import io.github.nikhil914.pdfapp.app.resources.recognize_text
import io.github.nikhil914.pdfapp.app.resources.redo
import io.github.nikhil914.pdfapp.app.resources.redo_what
import io.github.nikhil914.pdfapp.app.resources.save
import io.github.nikhil914.pdfapp.app.resources.save_as
import io.github.nikhil914.pdfapp.app.resources.saving
import io.github.nikhil914.pdfapp.app.resources.side_by_side_menu
import io.github.nikhil914.pdfapp.app.resources.sign
import io.github.nikhil914.pdfapp.app.resources.stop_reading
import io.github.nikhil914.pdfapp.app.resources.undo
import io.github.nikhil914.pdfapp.app.resources.undo_what
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.isPhone
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.editing.EditorState
import io.github.nikhil914.pdfapp.readaloud.ReadSelection
import io.github.nikhil914.pdfapp.readaloud.SpeechFollower
import io.github.nikhil914.pdfapp.readaloud.SpokenMarks
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderSlots
import io.github.nikhil914.pdfapp.reader.ReaderTool
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.ui.PlacingBar
import io.github.nikhil914.pdfapp.security.ui.PlacingTray
import io.github.nikhil914.pdfapp.security.ui.SecurityBack
import io.github.nikhil914.pdfapp.security.ui.SecurityDialogs
import io.github.nikhil914.pdfapp.security.ui.SecurityEntries
import io.github.nikhil914.pdfapp.security.ui.SecurityOverlay
import io.github.nikhil914.pdfapp.security.ui.SecurityStrip
import io.github.nikhil914.pdfapp.security.ui.SignedNote
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource

/** Going back puts the tools of [tab] away. */
@Composable
internal fun EditingBack(tab: DocumentTab, toolbox: Toolbox) {
    val annotating by toolbox.shown.collectAsState()
    val security by tab.security.state.collectAsState()
    val tools by tab.tools.state.collectAsState()
    OnBack(annotating && !security.redacting && security.placing == null, toolbox::toggle)
    OnBack(tools.tool != null || tools.selected != null) { tab.tools.choose(null) }
    SecurityBack(tab.security)
}

/**
 * The editing tools of [tab], placed into the reader.
 *
 * @param session the place in the document that they are for
 * @param follower keeps what is read aloud in view there
 * @param inUse false for the other one of two documents on screen, which leaves dialogs alone
 */
@Composable
internal fun editingSlots(
    tab: DocumentTab,
    session: ReaderSession,
    store: AppStore,
    actions: List<TabAction>,
    onCopy: (String) -> Unit,
    onOpenUri: (String) -> Unit,
    follower: SpeechFollower?,
    inUse: Boolean = true,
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
    val editor by tab.editor.state.collectAsState()
    val shown by tab.state.collectAsState()
    val stopMarkingUp = {
        toolbox.toggle()
        tab.tools.choose(null)
    }
    if (inUse) PlaceInView(tab, session)
    val narrator = store.narrator
    val isRead = narrator?.isReading(tab) == true
    return ReaderSlots(
        tools = listOf(
            ReaderTool(AppIcons.MarkUp, stringResource(Res.string.mark_up), ToolFamily.MarkUp, annotating && !securing, enabled = !securing, onClick = stopMarkingUp),
            ReaderTool(AppIcons.Sign, stringResource(Res.string.sign), ToolFamily.Sign, security.placing != null, security.canChange && !security.working) {
                tab.security.show(SecurityDialog.Signatures)
            },
            ReaderTool(AppIcons.Pages, stringResource(Res.string.pages), ToolFamily.Organize, enabled = editor.canEdit) {
                store.organizers.open(tab)
            },
        ),
        wideActions = {
            if (narrator != null) {
                ToolButton(AppIcons.ReadAloud, stringResource(Res.string.read_aloud), { narrator.toggle(tab, session) }, selected = isRead)
            }
            if (assistant != null) ToolButton(AppIcons.Ask, stringResource(Res.string.ask_ai), assistant::toggle, selected = asking)
            IconAction(AppIcons.Undo, undoLabel(editor), { store.undo(tab) }, enabled = editor.canUndo)
            IconAction(AppIcons.Redo, redoLabel(editor), { store.redo(tab) }, enabled = editor.canRedo)
            IconAction(AppIcons.Save, stringResource(Res.string.save), { store.save(tab) }, enabled = editor.isModified && !shown.saving)
        },
        menu = { close -> FileMenu(tab, session, store, actions, close) },
        status = when {
            shown.saving -> stringResource(Res.string.saving)
            editor.isModified -> stringResource(Res.string.not_saved)
            else -> null
        },
        holdsBars = annotating || securing,
        selectionTools = {
            if (editor.canAnnotate) SelectionTools(annotator)
            if (narrator != null) ReadSelection(narrator, tab.spoken, session)
        },
        offersSelection = !securing && tools.tool == null,
        modeBar = when {
            security.placing != null -> ({ PlacingBar() })
            annotating && !securing -> ({ MarkUpBar(annotator, stopMarkingUp) })
            else -> null
        },
        tray = when {
            security.placing != null -> ({ compact -> PlacingTray(tab.security, compact) })
            annotating && !securing -> ({ compact -> MarkUpTray(annotator, compact, stopMarkingUp) })
            else -> null
        },
        toolRow = {
            tab.recognition?.let { RecognitionStrip(it) }
            SecurityRow(tab, session)
            BoxWithConstraints { SecurityDialogs(tab.security, store.files, isPhone(maxWidth)) }
        },
        overlay = {
            AnnotationOverlay(annotator, Modifier.matchParentSize(), dialogs = inUse)
            if (inUse) {
                val covered = with(LocalDensity.current) { session.viewport.coveredBottom.toDp() }
                SignedNote(tab.security, { store.save(tab) }, Modifier.align(Alignment.BottomCenter).padding(bottom = covered))
            }
        },
        pageOverlay = { page, mapper ->
            if (narrator != null) SpokenMarks(narrator, tab.spoken, session, page, mapper)
            SecurityOverlay(tab.security, page, mapper)
        },
        footer = if (follower != null && narrator?.isReading() == true) ({ PlayerOver(narrator, follower, tab, store) }) else null,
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

/** Puts a signature that has no place yet in the middle of what is on screen, ready to be dragged. */
@Composable
private fun PlaceInView(tab: DocumentTab, session: ReaderSession) {
    val security by tab.security.state.collectAsState()
    if (security.placing.let { it == null || it.placement != null }) return
    LaunchedEffect(session) {
        val viewport = session.viewport
        val hit = snapshotFlow {
            val middle = (viewport.coveredTop + viewport.size.height - viewport.coveredBottom) / 2
            if (viewport.size.isEmpty()) null else session.hitTest(Offset(viewport.size.width / 2, middle))
        }.filterNotNull().first()
        val page = hit.mapper.toView(hit.content.geometry.box)
        tab.security.placeAt(hit.page, hit.point, page.width, page.height, hit.mapper)
    }
}

private val COMMENT_FILES = listOf("xfdf", "json", "xml")

/** Search results and selected text can be marked for redaction, each fitted to its lines. */
@Composable
private fun SecurityRow(tab: DocumentTab, session: ReaderSession) {
    val reader by session.store.state.collectAsState()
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
            { session.store.selectedRects()?.flatMap { (page, rects) -> rects.map { RedactionArea(page, it, line = true) } } }
        },
    )
}

@Composable
private fun undoLabel(editor: EditorState) =
    editor.undoLabel?.let { stringResource(Res.string.undo_what, it) } ?: stringResource(Res.string.undo)

@Composable
private fun redoLabel(editor: EditorState) =
    editor.redoLabel?.let { stringResource(Res.string.redo_what, it) } ?: stringResource(Res.string.redo)

@Composable
private fun FileMenu(tab: DocumentTab, session: ReaderSession, store: AppStore, actions: List<TabAction>, onClose: () -> Unit) {
    val editor by tab.editor.state.collectAsState()
    // The rarer tools have a page of their own, so that the menu stays short.
    var protecting by remember { mutableStateOf(false) }
    if (protecting) return SecurityEntries(tab.security, onClose)
    val pair = store.state.collectAsState().value.pair
    var pairing by remember { mutableStateOf(false) }
    if (pairing) return SideChoices(tab, store, onClose, store.sideBySide::start)

    @Composable
    fun entry(label: String, icon: ImageVector, enabled: Boolean = true, action: (DocumentTab) -> Unit) = MenuEntry(
        label,
        icon,
        {
            action(tab)
            onClose()
        },
        enabled = enabled,
    )
    store.narrator?.let { narrator ->
        entry(stringResource(if (narrator.isReading(tab)) Res.string.stop_reading else Res.string.read_aloud), AppIcons.ReadAloud, action = { narrator.toggle(it, session) })
    }
    if (tab.assistant != null) entry(stringResource(Res.string.ask_ai_menu), AppIcons.Ask) { it.assistant?.toggle() }
    if (pair == null) {
        MenuEntry(stringResource(Res.string.side_by_side_menu), AppIcons.SideBySide, { pairing = true })
    } else {
        entry(stringResource(Res.string.leave_side_by_side), AppIcons.SideBySide) { store.sideBySide.close() }
    }
    if (tab.recognition != null) {
        entry(stringResource(Res.string.recognize_text), AppIcons.RecognizeText, editor.canEdit) { it.recognition?.start() }
    }
    for (action in actions) entry(action.label, action.icon, action = action.run)
    entry(stringResource(Res.string.save), AppIcons.Save, editor.isModified, store::save)
    entry(stringResource(Res.string.save_as), AppIcons.Document, action = store::saveAs)
    HorizontalDivider()
    entry(undoLabel(editor), AppIcons.Undo, editor.canUndo, store::undo)
    entry(redoLabel(editor), AppIcons.Redo, editor.canRedo, store::redo)
    HorizontalDivider()
    MenuEntry(stringResource(Res.string.protect_menu), AppIcons.Protect, { protecting = true })
    entry(stringResource(Res.string.close_document), AppIcons.Close, action = store::close)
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
