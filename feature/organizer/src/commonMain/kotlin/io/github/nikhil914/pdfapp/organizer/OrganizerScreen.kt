package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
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
                ActionBar(store, state, withSelection = !compact) { tool = it }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Notices(state)
                if (state.plan.size == 0) {
                    EmptyPlan(store, Modifier.weight(1f).fillMaxWidth())
                } else {
                    PageGrid(store, state, thumbnails, grid, Modifier.weight(1f).fillMaxWidth())
                }
                if (compact && state.selection.isNotEmpty()) SelectionBar(store, state) { tool = it }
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
    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = store::dismissMessage,
            text = { Text(message) },
            confirmButton = { TextButton(store::dismissMessage) { Text("OK") } },
        )
    }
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
    Row(Modifier.fillMaxWidth().padding(4.dp, 4.dp, 12.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onLeave) { Icon(AppIcons.Close, "Close the page organizer") }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(
                pageCount(state.plan.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(store::apply, enabled = state.busy == null && state.plan.size > 0) {
            Text(if (store.isNewFile) "Save" else "Done")
        }
    }
}

@Composable
private fun ActionBar(store: OrganizerStore, state: OrganizerState, withSelection: Boolean, onTool: (Tool) -> Unit) {
    val mayArrange = store.isNewFile || state.info?.mayArrange == true
    val mayMark = state.info?.mayModify == true
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(store::undo, enabled = state.history.canUndo) { Text("Undo") }
        TextButton(store::redo, enabled = state.history.canRedo) { Text("Redo") }
        Separator()
        MenuButton("Insert", enabled = mayArrange) { entry ->
            entry("Pages from a PDF…") { store.insertFiles(FileKind.Pdf) }
            entry("Pictures as pages…") { store.insertFiles(FileKind.Image) }
            HorizontalDivider()
            entry("Blank page") { store.insertBlank(PagePattern.Blank) }
            entry("Lined page") { store.insertBlank(PagePattern.Lined) }
            entry("Grid page") { store.insertBlank(PagePattern.Grid) }
        }
        if (!store.isNewFile) {
            MenuButton("Add", enabled = mayMark) { entry ->
                entry("Text…") { onTool(Tool.TextBox()) }
                entry("Picture…") { store.pickPicture { onTool(Tool.Picture(it)) } }
                entry("Watermark…") { onTool(Tool.Watermark) }
                entry("Header, footer and page numbers…") { onTool(Tool.HeaderFooter) }
                if (state.marks.isNotEmpty()) {
                    HorizontalDivider()
                    entry("Added items…") { onTool(Tool.Marks) }
                }
            }
        }
        MenuButton("Document", enabled = state.plan.size > 0) { entry ->
            entry("Select all pages") { store.selectAll() }
            entry("Split into files…") { onTool(Tool.Split) }
            if (!store.isNewFile && mayMark) entry("Make the file smaller…") { onTool(Tool.Compress) }
        }
        if (withSelection && state.selection.isNotEmpty()) {
            Separator()
            SelectionActions(store, state, mayArrange, onTool)
        }
    }
}

/** What can be done with the selected pages, for screens too narrow to hold it all in [ActionBar]. */
@Composable
private fun SelectionBar(store: OrganizerStore, state: OrganizerState, onTool: (Tool) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { SelectionActions(store, state, store.isNewFile || state.info?.mayArrange == true, onTool) }
    }
}

@Composable
private fun SelectionActions(store: OrganizerStore, state: OrganizerState, mayArrange: Boolean, onTool: (Tool) -> Unit) {
    Text("${state.selection.size} selected", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
    TextButton({ store.rotate(-1) }, enabled = mayArrange) { Text("Rotate left") }
    TextButton({ store.rotate(1) }, enabled = mayArrange) { Text("Rotate right") }
    TextButton(store::delete, enabled = mayArrange) { Text("Delete") }
    TextButton(store::duplicate, enabled = mayArrange) { Text("Duplicate") }
    TextButton({ onTool(Tool.Crop) }, enabled = mayArrange) { Text("Crop") }
    TextButton(store::extract, enabled = mayArrange) { Text("Extract") }
    TextButton(store::clearSelection) { Text("Clear") }
}

@Composable
private fun Separator() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))

@Composable
private fun MenuButton(
    label: String,
    enabled: Boolean,
    content: @Composable (entry: @Composable (String, () -> Unit) -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, enabled = enabled) {
            Text(label)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            content { text, action ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        action()
                    },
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
        confirmButton = { TextButton({ onAnswer(password) }) { Text("Add") } },
        dismissButton = { TextButton({ onAnswer(null) }) { Text("Skip this file") } },
    )
}

internal fun pageCount(count: Int) = if (count == 1) "1 page" else "$count pages"

private val COMPACT_WIDTH = 720.dp
