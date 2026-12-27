package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppMenu
import io.github.nikhil914.pdfapp.designsystem.Artwork
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Illustration
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.colors
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.engine.PlacedMark
import kotlinx.coroutines.flow.first

/** The tool that is open over the page grid. */
private sealed interface Tool {
    data object Crop : Tool
    data object Watermark : Tool
    data object HeaderFooter : Tool
    data class TextBox(val old: PlacedMark? = null) : Tool
    class Picture(val picture: ChosenPicture) : Tool
    data object Split : Tool
    data object Compress : Tool
    data object Marks : Tool
}

/**
 * [onClose] is called when the user leaves; the caller closes [store].
 *
 * @param shrink starts with making the file smaller, and leaves when that is given up
 */
@Composable
fun OrganizerScreen(
    store: OrganizerStore,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    shrink: Boolean = false,
) {
    val state by store.state.collectAsState()
    val thumbnails = rememberThumbnails(state.sources)
    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var discarding by remember { mutableStateOf(false) }
    val leave = { if (state.isChanged) discarding = true else onClose() }

    OnBack {
        when {
            // Whatever is being written finishes by itself.
            state.busy != null -> Unit
            tool != null -> tool = null
            state.selection.isNotEmpty() -> store.clearSelection()
            else -> leave()
        }
    }

    LaunchedEffect(state.finished, state.message) { if (state.finished && state.message == null) onClose() }
    LaunchedEffect(tool) { if (tool == null) focus.requestFocus() }
    LaunchedEffect(shrink) {
        if (shrink && store.state.first { it.busy == null }.info?.mayModify == true) tool = Tool.Compress
    }

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints {
            val compact = maxWidth < COMPACT_WIDTH
            Column(
                Modifier
                    .fillMaxSize()
                    .focusRequester(focus)
                    .onKeyEvent { state.busy == null && tool == null && handleKey(it, store, state, leave) }
                    .focusable(),
            ) {
                TitleBar(store, state, title, leave)
                if (!compact) ActionBar(store, state, compact = false) { tool = it }
                Notices(state)
                if (state.plan.size == 0) {
                    EmptyPlan(store, Modifier.weight(1f).fillMaxWidth())
                } else {
                    PageGrid(store, state, thumbnails, grid, Modifier.weight(1f).fillMaxWidth())
                }
                if (compact) ActionBar(store, state, compact = true) { tool = it }
            }
            tool?.let {
                OpenTool(it, store, state, thumbnails) { next ->
                    tool = next
                    if (shrink && next == null && store.state.value.run { busy == null && !isChanged }) onClose()
                }
            }
            state.busy?.let { Busy(it) }
        }
    }
    state.password?.let { PasswordDialog(it, store::answerPassword) }
    state.message?.let { ResultDialog(it, state.success, store::dismissMessage) }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(if (store.isNewFile) "Discard the new document?" else "Discard page changes?") },
            text = {
                Text(
                    if (store.isNewFile) {
                        "It has not been saved yet."
                    } else {
                        "The changes you made to the pages have not been applied to the document."
                    },
                )
            },
            confirmButton = { TextButton(onClose) { Text("Discard") } },
            dismissButton = { TextButton({ discarding = false }) { Text("Keep editing") } },
        )
    }
}

private fun handleKey(event: KeyEvent, store: OrganizerStore, state: OrganizerState, onLeave: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val command = event.isCtrlPressed || event.isMetaPressed
    when {
        command && event.key == Key.A -> store.selectAll()
        command && event.key == Key.Z -> if (event.isShiftPressed) store.redo() else store.undo()
        command && event.key == Key.Y -> store.redo()
        event.key == Key.Delete || event.key == Key.Backspace -> if (state.selection.isNotEmpty()) store.delete()
        event.key == Key.Escape -> if (state.selection.isNotEmpty()) store.clearSelection() else onLeave()
        else -> return false
    }
    return true
}

@Composable
private fun OpenTool(
    tool: Tool,
    store: OrganizerStore,
    state: OrganizerState,
    thumbnails: Thumbnails,
    onChange: (Tool?) -> Unit,
) {
    val close = { onChange(null) }
    when (tool) {
        Tool.Crop -> CropPane(store, state, thumbnails, close)
        Tool.Watermark -> WatermarkPane(store, state, close)
        Tool.HeaderFooter -> HeaderFooterPane(store, state, close)
        is Tool.TextBox -> TextBoxPane(store, state, tool.old, close)
        is Tool.Picture -> PicturePane(store, state, tool.picture, close)
        Tool.Split -> SplitDialog(store, state, close)
        Tool.Compress -> CompressDialog(store, close)
        Tool.Marks -> MarksDialog(store, state, onEdit = { onChange(Tool.TextBox(it)) }, onDismiss = close)
    }
}

@Composable
private fun TitleBar(store: OrganizerStore, state: OrganizerState, title: String, onLeave: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(4.dp, 4.dp, 12.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(AppIcons.Close, "Close the page organizer", onLeave)
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(
                pageCount(state.plan.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconAction(AppIcons.Undo, state.history.undoLabel?.let { "Undo: $it" } ?: "Undo", store::undo, enabled = state.history.canUndo)
        IconAction(AppIcons.Redo, state.history.redoLabel?.let { "Redo: $it" } ?: "Redo", store::redo, enabled = state.history.canRedo)
        Button(store::apply, Modifier.padding(start = 4.dp), enabled = state.busy == null && state.plan.size > 0) {
            Text(if (store.isNewFile) "Save" else "Done")
        }
    }
}

/**
 * What can be done with the document, or with the selected pages while there are some. On a phone
 * it lies at the bottom and keeps what does not fit under "More".
 */
@Composable
private fun ActionBar(store: OrganizerStore, state: OrganizerState, compact: Boolean, onTool: (Tool) -> Unit) {
    val mayArrange = store.isNewFile || state.info?.mayArrange == true
    val mayMark = !store.isNewFile && state.info?.mayModify == true
    val selecting = state.selection.isNotEmpty()
    Surface(color = if (selecting) ToolFamily.Organize.colors.container else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth()) {
            if (selecting && compact) Selected(store, state, Modifier.fillMaxWidth().padding(start = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(4.dp),
                horizontalArrangement = if (compact) Arrangement.SpaceEvenly else Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // On a phone everything shares the width. With more room each is as wide as its name.
                val size = if (compact) Modifier.weight(1f) else Modifier
                if (selecting) {
                    if (!compact) Selected(store, state, Modifier.padding(start = 12.dp, end = 12.dp))
                    ToolButton(AppIcons.RotateRight, "Rotate right", { store.rotate(1) }, size, enabled = mayArrange)
                    ToolButton(AppIcons.Duplicate, "Duplicate", store::duplicate, size, enabled = mayArrange)
                    ToolButton(AppIcons.Extract, "Extract", store::extract, size, enabled = mayArrange)
                    ToolButton(AppIcons.Delete, "Delete", store::delete, size, enabled = mayArrange)
                    if (!compact) {
                        ToolButton(AppIcons.RotateLeft, "Rotate left", { store.rotate(-1) }, enabled = mayArrange)
                        ToolButton(AppIcons.Crop, "Crop", { onTool(Tool.Crop) }, enabled = mayArrange)
                        InsertMenu(store, mayArrange, size)
                        AddMenu(store, state, mayMark, size, onTool)
                    } else {
                        MenuTool(AppIcons.More, "More", enabled = true, size) { entry ->
                            entry("Rotate left", AppIcons.RotateLeft, mayArrange) { store.rotate(-1) }
                            entry("Crop…", AppIcons.Crop, mayArrange) { onTool(Tool.Crop) }
                            HorizontalDivider()
                            InsertEntries(store, mayArrange, entry)
                            if (mayMark) {
                                HorizontalDivider()
                                AddEntries(store, state, entry, onTool)
                            }
                        }
                    }
                } else {
                    InsertMenu(store, mayArrange, size)
                    if (!store.isNewFile) AddMenu(store, state, mayMark, size, onTool)
                    ToolButton(AppIcons.Check, "Select all", store::selectAll, size, enabled = state.plan.size > 0)
                    ToolButton(AppIcons.Split, "Split", { onTool(Tool.Split) }, size, enabled = state.plan.size > 0)
                    if (!store.isNewFile) ToolButton(AppIcons.Shrink, "Make smaller", { onTool(Tool.Compress) }, size, enabled = mayMark)
                }
            }
        }
    }
}

@Composable
private fun Selected(store: OrganizerStore, state: OrganizerState, modifier: Modifier) {
    val color = ToolFamily.Organize.colors.content
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val count = state.selection.size
        Text(
            if (count == 1) "1 page selected" else "$count pages selected",
            Modifier.weight(1f, fill = false),
            color = color,
            style = MaterialTheme.typography.labelLarge,
        )
        IconAction(AppIcons.Close, "Clear the selection", store::clearSelection, tint = color)
    }
}

private typealias Entry = @Composable (text: String, icon: ImageVector, enabled: Boolean, action: () -> Unit) -> Unit

@Composable
private fun InsertMenu(store: OrganizerStore, enabled: Boolean, modifier: Modifier) =
    MenuTool(AppIcons.Add, "Insert", enabled, modifier) { entry -> InsertEntries(store, true, entry) }

@Composable
private fun InsertEntries(store: OrganizerStore, enabled: Boolean, entry: Entry) {
    entry("Pages from a PDF…", AppIcons.Document, enabled) { store.insertFiles(FileKind.Pdf) }
    entry("Pictures as pages…", AppIcons.Pictures, enabled) { store.insertFiles(FileKind.Image) }
    entry("Blank page", AppIcons.BlankPage, enabled) { store.insertBlank(PagePattern.Blank) }
    entry("Lined page", AppIcons.LinedPage, enabled) { store.insertBlank(PagePattern.Lined) }
    entry("Grid page", AppIcons.GridPage, enabled) { store.insertBlank(PagePattern.Grid) }
}

@Composable
private fun AddMenu(store: OrganizerStore, state: OrganizerState, enabled: Boolean, modifier: Modifier, onTool: (Tool) -> Unit) =
    MenuTool(AppIcons.MarkUp, "Add to pages", enabled, modifier) { entry -> AddEntries(store, state, entry, onTool) }

@Composable
private fun AddEntries(store: OrganizerStore, state: OrganizerState, entry: Entry, onTool: (Tool) -> Unit) {
    entry("Text…", AppIcons.PageText, true) { onTool(Tool.TextBox()) }
    entry("Picture…", AppIcons.Pictures, true) { store.pickPicture { onTool(Tool.Picture(it)) } }
    entry("Watermark…", AppIcons.Watermark, true) { onTool(Tool.Watermark) }
    entry("Header, footer and page numbers…", AppIcons.HeaderFooter, true) { onTool(Tool.HeaderFooter) }
    if (state.marks.isNotEmpty()) entry("Added items…", AppIcons.List, true) { onTool(Tool.Marks) }
}

/** A tool that opens a menu. */
@Composable
private fun MenuTool(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    content: @Composable (entry: Entry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        ToolButton(icon, label, { open = true }, enabled = enabled)
        AppMenu(open, { open = false }) {
            content { text, entryIcon, entryEnabled, action ->
                MenuEntry(
                    text,
                    entryIcon,
                    onClick = {
                        open = false
                        action()
                    },
                    enabled = entryEnabled,
                )
            }
        }
    }
}

@Composable
private fun Notices(state: OrganizerState) {
    val info = state.info ?: return
    if (info.signed) Banner("This document is signed. Any change made here ends the validity of its signatures.", tone = Tone.Warning)
    if (!info.mayArrange) {
        Banner("The author of this document does not allow its pages to be rearranged. The owner password lifts this.")
    } else if (!info.mayModify) {
        Banner("The author of this document does not allow anything to be added to its pages. The owner password lifts this.")
    }
}

@Composable
private fun EmptyPlan(store: OrganizerStore, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        EmptyState(
            AppIcons.Combine,
            "Put a new PDF together",
            "Add PDFs or pictures, then put their pages in order.",
            family = ToolFamily.Organize,
        ) {
            Button({ store.insertFiles(FileKind.Pdf) }) { Text("Add PDFs") }
            OutlinedButton({ store.insertFiles(FileKind.Image) }) { Text("Add pictures") }
        }
    }
}

/** What came of a tool. [success] is the headline when it went well. */
@Composable
private fun ResultDialog(message: String, success: String?, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = success?.let { { Illustration(Artwork.Success, 112.dp) } },
    title = success?.let { { Text(it) } },
    text = { Text(message) },
    confirmButton = { Button(onDismiss) { Text("OK") } },
)

/** Covers the screen, so nothing can be changed halfway through. */
@Composable
private fun Busy(label: String) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().clickable(interaction, indication = null) {}) {
        Column(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                "$label…",
                Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp, 6.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun PasswordDialog(prompt: PasswordPrompt, onAnswer: (String?) -> Unit) {
    var password by remember(prompt) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        title = { Text("Password needed") },
        text = {
            OutlinedTextField(
                password,
                { password = it },
                label = { Text(prompt.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingText = { if (prompt.wrong) Text("That password did not work.") },
                isError = prompt.wrong,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onAnswer(password) }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { Button({ onAnswer(password) }) { Text("Add") } },
        dismissButton = { TextButton({ onAnswer(null) }) { Text("Skip this file") } },
    )
}

internal fun pageCount(count: Int) = if (count == 1) "1 page" else "$count pages"

private val COMPACT_WIDTH = 720.dp
