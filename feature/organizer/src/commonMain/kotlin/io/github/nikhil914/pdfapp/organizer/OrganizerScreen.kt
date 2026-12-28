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
import io.github.nikhil914.pdfapp.designsystem.DialogIllustration
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.colors
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.add
import io.github.nikhil914.pdfapp.organizer.resources.add_pdfs
import io.github.nikhil914.pdfapp.organizer.resources.add_pictures
import io.github.nikhil914.pdfapp.organizer.resources.add_to_pages
import io.github.nikhil914.pdfapp.organizer.resources.clear_selection
import io.github.nikhil914.pdfapp.organizer.resources.close_organizer
import io.github.nikhil914.pdfapp.organizer.resources.crop
import io.github.nikhil914.pdfapp.organizer.resources.crop_menu
import io.github.nikhil914.pdfapp.organizer.resources.delete
import io.github.nikhil914.pdfapp.organizer.resources.discard
import io.github.nikhil914.pdfapp.organizer.resources.discard_new_text
import io.github.nikhil914.pdfapp.organizer.resources.discard_new_title
import io.github.nikhil914.pdfapp.organizer.resources.discard_text
import io.github.nikhil914.pdfapp.organizer.resources.discard_title
import io.github.nikhil914.pdfapp.organizer.resources.done
import io.github.nikhil914.pdfapp.organizer.resources.duplicate
import io.github.nikhil914.pdfapp.organizer.resources.empty_text
import io.github.nikhil914.pdfapp.organizer.resources.empty_title
import io.github.nikhil914.pdfapp.organizer.resources.extract
import io.github.nikhil914.pdfapp.organizer.resources.insert
import io.github.nikhil914.pdfapp.organizer.resources.insert_blank
import io.github.nikhil914.pdfapp.organizer.resources.insert_grid
import io.github.nikhil914.pdfapp.organizer.resources.insert_lined
import io.github.nikhil914.pdfapp.organizer.resources.insert_pdf
import io.github.nikhil914.pdfapp.organizer.resources.insert_pictures
import io.github.nikhil914.pdfapp.organizer.resources.keep_editing
import io.github.nikhil914.pdfapp.organizer.resources.make_smaller
import io.github.nikhil914.pdfapp.organizer.resources.menu_added
import io.github.nikhil914.pdfapp.organizer.resources.menu_header
import io.github.nikhil914.pdfapp.organizer.resources.menu_picture
import io.github.nikhil914.pdfapp.organizer.resources.menu_text
import io.github.nikhil914.pdfapp.organizer.resources.menu_watermark
import io.github.nikhil914.pdfapp.organizer.resources.more
import io.github.nikhil914.pdfapp.organizer.resources.notice_arrange
import io.github.nikhil914.pdfapp.organizer.resources.notice_modify
import io.github.nikhil914.pdfapp.organizer.resources.notice_signed
import io.github.nikhil914.pdfapp.organizer.resources.ok
import io.github.nikhil914.pdfapp.organizer.resources.page_count
import io.github.nikhil914.pdfapp.organizer.resources.pages_selected
import io.github.nikhil914.pdfapp.organizer.resources.password_skip
import io.github.nikhil914.pdfapp.organizer.resources.password_title
import io.github.nikhil914.pdfapp.organizer.resources.password_wrong
import io.github.nikhil914.pdfapp.organizer.resources.redo
import io.github.nikhil914.pdfapp.organizer.resources.redo_step
import io.github.nikhil914.pdfapp.organizer.resources.rotate_left
import io.github.nikhil914.pdfapp.organizer.resources.rotate_right
import io.github.nikhil914.pdfapp.organizer.resources.save
import io.github.nikhil914.pdfapp.organizer.resources.select_all
import io.github.nikhil914.pdfapp.organizer.resources.split
import io.github.nikhil914.pdfapp.organizer.resources.undo
import io.github.nikhil914.pdfapp.organizer.resources.undo_step
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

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
            title = { Text(if (store.isNewFile) stringResource(Res.string.discard_new_title) else stringResource(Res.string.discard_title)) },
            text = {
                Text(
                    if (store.isNewFile) {
                        stringResource(Res.string.discard_new_text)
                    } else {
                        stringResource(Res.string.discard_text)
                    },
                )
            },
            confirmButton = { TextButton(onClose) { Text(stringResource(Res.string.discard)) } },
            dismissButton = { TextButton({ discarding = false }) { Text(stringResource(Res.string.keep_editing)) } },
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
        IconAction(AppIcons.Close, stringResource(Res.string.close_organizer), onLeave)
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(
                pageCount(state.plan.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconAction(AppIcons.Undo, state.history.undoLabel?.let { stringResource(Res.string.undo_step, it) } ?: stringResource(Res.string.undo), store::undo, enabled = state.history.canUndo)
        IconAction(AppIcons.Redo, state.history.redoLabel?.let { stringResource(Res.string.redo_step, it) } ?: stringResource(Res.string.redo), store::redo, enabled = state.history.canRedo)
        Button(store::apply, Modifier.padding(start = 4.dp), enabled = state.busy == null && state.plan.size > 0) {
            Text(if (store.isNewFile) stringResource(Res.string.save) else stringResource(Res.string.done))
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
                    ToolButton(AppIcons.RotateRight, stringResource(Res.string.rotate_right), { store.rotate(1) }, size, enabled = mayArrange)
                    ToolButton(AppIcons.Duplicate, stringResource(Res.string.duplicate), store::duplicate, size, enabled = mayArrange)
                    ToolButton(AppIcons.Extract, stringResource(Res.string.extract), store::extract, size, enabled = mayArrange)
                    ToolButton(AppIcons.Delete, stringResource(Res.string.delete), store::delete, size, enabled = mayArrange)
                    if (!compact) {
                        ToolButton(AppIcons.RotateLeft, stringResource(Res.string.rotate_left), { store.rotate(-1) }, enabled = mayArrange)
                        ToolButton(AppIcons.Crop, stringResource(Res.string.crop), { onTool(Tool.Crop) }, enabled = mayArrange)
                        InsertMenu(store, mayArrange, size)
                        AddMenu(store, state, mayMark, size, onTool)
                    } else {
                        MenuTool(AppIcons.More, stringResource(Res.string.more), enabled = true, size) { entry ->
                            entry(stringResource(Res.string.rotate_left), AppIcons.RotateLeft, mayArrange) { store.rotate(-1) }
                            entry(stringResource(Res.string.crop_menu), AppIcons.Crop, mayArrange) { onTool(Tool.Crop) }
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
                    ToolButton(AppIcons.Check, stringResource(Res.string.select_all), store::selectAll, size, enabled = state.plan.size > 0)
                    ToolButton(AppIcons.Split, stringResource(Res.string.split), { onTool(Tool.Split) }, size, enabled = state.plan.size > 0)
                    if (!store.isNewFile) ToolButton(AppIcons.Shrink, stringResource(Res.string.make_smaller), { onTool(Tool.Compress) }, size, enabled = mayMark)
                }
            }
        }
    }
}

@Composable
private fun Selected(store: OrganizerStore, state: OrganizerState, modifier: Modifier) {
    val color = ToolFamily.Organize.colors.content
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            pluralStringResource(Res.plurals.pages_selected, state.selection.size, state.selection.size),
            Modifier.weight(1f, fill = false),
            color = color,
            style = MaterialTheme.typography.labelLarge,
        )
        IconAction(AppIcons.Close, stringResource(Res.string.clear_selection), store::clearSelection, tint = color)
    }
}

private typealias Entry = @Composable (text: String, icon: ImageVector, enabled: Boolean, action: () -> Unit) -> Unit

@Composable
private fun InsertMenu(store: OrganizerStore, enabled: Boolean, modifier: Modifier) =
    MenuTool(AppIcons.Add, stringResource(Res.string.insert), enabled, modifier) { entry -> InsertEntries(store, true, entry) }

@Composable
private fun InsertEntries(store: OrganizerStore, enabled: Boolean, entry: Entry) {
    entry(stringResource(Res.string.insert_pdf), AppIcons.Document, enabled) { store.insertFiles(FileKind.Pdf) }
    entry(stringResource(Res.string.insert_pictures), AppIcons.Pictures, enabled) { store.insertFiles(FileKind.Image) }
    entry(stringResource(Res.string.insert_blank), AppIcons.BlankPage, enabled) { store.insertBlank(PagePattern.Blank) }
    entry(stringResource(Res.string.insert_lined), AppIcons.LinedPage, enabled) { store.insertBlank(PagePattern.Lined) }
    entry(stringResource(Res.string.insert_grid), AppIcons.GridPage, enabled) { store.insertBlank(PagePattern.Grid) }
}

@Composable
private fun AddMenu(store: OrganizerStore, state: OrganizerState, enabled: Boolean, modifier: Modifier, onTool: (Tool) -> Unit) =
    MenuTool(AppIcons.MarkUp, stringResource(Res.string.add_to_pages), enabled, modifier) { entry -> AddEntries(store, state, entry, onTool) }

@Composable
private fun AddEntries(store: OrganizerStore, state: OrganizerState, entry: Entry, onTool: (Tool) -> Unit) {
    entry(stringResource(Res.string.menu_text), AppIcons.PageText, true) { onTool(Tool.TextBox()) }
    entry(stringResource(Res.string.menu_picture), AppIcons.Pictures, true) { store.pickPicture { onTool(Tool.Picture(it)) } }
    entry(stringResource(Res.string.menu_watermark), AppIcons.Watermark, true) { onTool(Tool.Watermark) }
    entry(stringResource(Res.string.menu_header), AppIcons.HeaderFooter, true) { onTool(Tool.HeaderFooter) }
    if (state.marks.isNotEmpty()) entry(stringResource(Res.string.menu_added), AppIcons.List, true) { onTool(Tool.Marks) }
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
    if (info.signed) Banner(stringResource(Res.string.notice_signed), tone = Tone.Warning)
    if (!info.mayArrange) {
        Banner(stringResource(Res.string.notice_arrange))
    } else if (!info.mayModify) {
        Banner(stringResource(Res.string.notice_modify))
    }
}

@Composable
private fun EmptyPlan(store: OrganizerStore, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        EmptyState(
            AppIcons.Combine,
            stringResource(Res.string.empty_title),
            stringResource(Res.string.empty_text),
            family = ToolFamily.Organize,
        ) {
            Button({ store.insertFiles(FileKind.Pdf) }) { Text(stringResource(Res.string.add_pdfs)) }
            OutlinedButton({ store.insertFiles(FileKind.Image) }) { Text(stringResource(Res.string.add_pictures)) }
        }
    }
}

/** What came of a tool. [success] is the headline when it went well. */
@Composable
private fun ResultDialog(message: String, success: String?, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = success?.let { { DialogIllustration(Artwork.Success) } },
    title = success?.let { { Text(it) } },
    text = { Text(message) },
    confirmButton = { Button(onDismiss) { Text(stringResource(Res.string.ok)) } },
)

/** Covers the screen, so nothing can be changed halfway through. */
@Composable
private fun Busy(label: String) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().clickable(interaction, indication = null) {}) {
        Column(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (label.isNotEmpty()) Text(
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
        title = { Text(stringResource(Res.string.password_title)) },
        text = {
            OutlinedTextField(
                password,
                { password = it },
                label = { Text(prompt.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingText = { if (prompt.wrong) Text(stringResource(Res.string.password_wrong)) },
                isError = prompt.wrong,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onAnswer(password) }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { Button({ onAnswer(password) }) { Text(stringResource(Res.string.add)) } },
        dismissButton = { TextButton({ onAnswer(null) }) { Text(stringResource(Res.string.password_skip)) } },
    )
}

@Composable
internal fun pageCount(count: Int) = pluralStringResource(Res.plurals.page_count, count, count)

private val COMPACT_WIDTH = 720.dp
