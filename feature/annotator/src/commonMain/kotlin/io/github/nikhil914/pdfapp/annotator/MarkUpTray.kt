package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.comment
import io.github.nikhil914.pdfapp.annotator.resources.delete
import io.github.nikhil914.pdfapp.annotator.resources.done
import io.github.nikhil914.pdfapp.annotator.resources.edit_text
import io.github.nikhil914.pdfapp.annotator.resources.erase_part
import io.github.nikhil914.pdfapp.annotator.resources.erase_strokes
import io.github.nikhil914.pdfapp.annotator.resources.group_add
import io.github.nikhil914.pdfapp.annotator.resources.group_draw
import io.github.nikhil914.pdfapp.annotator.resources.group_shapes
import io.github.nikhil914.pdfapp.annotator.resources.group_text
import io.github.nikhil914.pdfapp.annotator.resources.mark_up
import io.github.nikhil914.pdfapp.annotator.resources.more_tools
import io.github.nikhil914.pdfapp.annotator.resources.pick_a_tool
import io.github.nikhil914.pdfapp.annotator.resources.redo
import io.github.nikhil914.pdfapp.annotator.resources.redo_what
import io.github.nikhil914.pdfapp.annotator.resources.stamp_now
import io.github.nikhil914.pdfapp.annotator.resources.style
import io.github.nikhil914.pdfapp.annotator.resources.tool_arrow
import io.github.nikhil914.pdfapp.annotator.resources.tool_box
import io.github.nikhil914.pdfapp.annotator.resources.tool_callout
import io.github.nikhil914.pdfapp.annotator.resources.tool_cloud
import io.github.nikhil914.pdfapp.annotator.resources.tool_cross_out
import io.github.nikhil914.pdfapp.annotator.resources.tool_eraser
import io.github.nikhil914.pdfapp.annotator.resources.tool_highlight
import io.github.nikhil914.pdfapp.annotator.resources.tool_highlighter
import io.github.nikhil914.pdfapp.annotator.resources.tool_line
import io.github.nikhil914.pdfapp.annotator.resources.tool_note
import io.github.nikhil914.pdfapp.annotator.resources.tool_oval
import io.github.nikhil914.pdfapp.annotator.resources.tool_pen
import io.github.nikhil914.pdfapp.annotator.resources.tool_squiggly
import io.github.nikhil914.pdfapp.annotator.resources.tool_stamp
import io.github.nikhil914.pdfapp.annotator.resources.tool_text
import io.github.nikhil914.pdfapp.annotator.resources.tool_underline
import io.github.nikhil914.pdfapp.annotator.resources.undo
import io.github.nikhil914.pdfapp.annotator.resources.undo_what
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppSheet
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.editing.tools.ToolState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The bar at the top of a phone while marking up. */
@Composable
fun RowScope.MarkUpBar(annotator: Annotator, onDone: () -> Unit) {
    History(annotator)
    Text(
        stringResource(Res.string.mark_up),
        Modifier.weight(1f).padding(horizontal = Space.Small).semantics { heading() },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleSmall,
    )
    Button(onDone, Modifier.padding(end = Space.Small)) { Text(stringResource(Res.string.done)) }
}

@Composable
private fun History(annotator: Annotator) {
    val editing by annotator.editor.state.collectAsState()
    val undo = editing.undoLabel?.let { stringResource(Res.string.undo_what, it) } ?: stringResource(Res.string.undo)
    val redo = editing.redoLabel?.let { stringResource(Res.string.redo_what, it) } ?: stringResource(Res.string.redo)
    IconAction(AppIcons.Undo, undo, annotator.undo, enabled = editing.canUndo && editing.canEdit)
    IconAction(AppIcons.Redo, redo, annotator.redo, enabled = editing.canRedo && editing.canEdit)
}

/**
 * The tools and the choices for the current one: in two rows at the bottom of a phone, in one row
 * where there is room. Both rows are always there, so that choosing something does not move the page.
 */
@Composable
fun MarkUpTray(annotator: Annotator, compact: Boolean, onDone: () -> Unit) {
    val state by annotator.tools.state.collectAsState()
    val editing by annotator.editor.state.collectAsState()
    val selected = state.selected?.let(editing.annotations::get)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val refusal = editing.stored.refusal
            when {
                refusal != null -> Text(refusal, Modifier.padding(Space.Large, Space.Medium), style = MaterialTheme.typography.bodyMedium)
                compact -> Column(Modifier.padding(Space.XSmall)) {
                    OptionRow { Options(annotator, state, selected, compact) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(top = Space.XSmall)) {
                        MainTools(annotator, state, editing.canEdit, compact, Modifier.weight(1f))
                    }
                }
                maxWidth < ONE_ROW -> Column(Modifier.padding(Space.XSmall)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MainTools(annotator, state, editing.canEdit, compact)
                        Spacer(Modifier.weight(1f))
                        // The toolbar above has these only where it is wider.
                        History(annotator)
                        Button(onDone, Modifier.padding(end = Space.Small)) { Text(stringResource(Res.string.done)) }
                    }
                    OptionRow { Options(annotator, state, selected, compact) }
                }
                else -> Row(Modifier.padding(Space.Small, Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
                    MainTools(annotator, state, editing.canEdit, compact)
                    VerticalDivider(Modifier.height(36.dp).padding(horizontal = Space.Small))
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Options(annotator, state, selected, compact) }
                    Button(onDone) { Text(stringResource(Res.string.done)) }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.XSmall), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
private fun MainTools(annotator: Annotator, state: ToolState, enabled: Boolean, compact: Boolean, modifier: Modifier = Modifier) {
    val reading by annotator.reader.store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var more by remember { mutableStateOf(false) }

    fun pick(tool: Tool) {
        // With text selected, a text tool marks it at once.
        if (tool.marksText && reading.selection != null) {
            scope.launch { annotator.markSelection(MarkupKind.valueOf(tool.name)) }
        } else {
            annotator.tools.choose(tool.takeIf { it != state.tool })
        }
    }

    for (tool in MAIN) {
        ToolButton(ToolIcons[tool], stringResource(tool.shortName), { pick(tool) }, modifier, state.tool == tool, enabled, ToolFamily.MarkUp)
    }
    // A tool from the second page takes the place of the button that leads there.
    val other = state.tool?.takeIf { it !in MAIN }
    Box(modifier) {
        ToolButton(
            other?.let(ToolIcons::get) ?: MoreIcon,
            stringResource(other?.shortName ?: Res.string.more_tools),
            { more = true },
            if (compact) Modifier.fillMaxWidth() else Modifier,
            selected = other != null,
            enabled = enabled,
            family = ToolFamily.MarkUp,
        )
        val choose = { tool: Tool ->
            more = false
            pick(tool)
        }
        if (compact) {
            if (more) AppSheet({ more = false }, stringResource(Res.string.more_tools)) { AllTools(state, choose) }
        } else {
            DropdownMenu(more, { more = false }) {
                Column(Modifier.width(340.dp).padding(horizontal = Space.Large)) { AllTools(state, choose) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllTools(state: ToolState, onTool: (Tool) -> Unit) {
    for ((title, tools) in GROUPS) {
        Text(
            stringResource(title),
            Modifier.padding(top = Space.Medium, bottom = Space.XSmall).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.XSmall), verticalArrangement = Arrangement.spacedBy(Space.XSmall)) {
            for (tool in tools) {
                ToolButton(
                    ToolIcons[tool],
                    stringResource(tool.shortName),
                    { onTool(tool) },
                    Modifier.widthIn(min = 72.dp),
                    selected = state.tool == tool,
                    family = ToolFamily.MarkUp,
                )
            }
        }
    }
}

/** What belongs to the chosen tool or annotation, with everything beyond the usual behind Style. */
@Composable
private fun RowScope.Options(annotator: Annotator, state: ToolState, selected: PdfAnnotation?, compact: Boolean) {
    val tools = annotator.tools
    val settings = state.settings
    val target = StyleTarget.of(state, selected)
    if (selected != null) {
        IconAction(ToolIcons.Comment, stringResource(Res.string.comment), { tools.openComment(selected.id) })
        if (selected.shape is AnnotationShape.TextBox) IconAction(ToolIcons[Tool.Text], stringResource(Res.string.edit_text), { tools.editText(selected) })
        IconAction(AppIcons.Delete, stringResource(Res.string.delete), { tools.delete(selected.id) })
        Spacer(Modifier.weight(1f))
        if (target != null) StyleButton(annotator, state, target, compact)
        return
    }
    when (state.tool) {
        null -> Text(
            stringResource(Res.string.pick_a_tool),
            Modifier.weight(1f).padding(horizontal = Space.Small),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Tool.Eraser -> {
            FilterChip(!settings.eraseWholeStrokes, { tools.change(settings.copy(eraseWholeStrokes = false)) }, { Text(stringResource(Res.string.erase_part)) })
            Spacer(Modifier.width(Space.Small))
            FilterChip(settings.eraseWholeStrokes, { tools.change(settings.copy(eraseWholeStrokes = true)) }, { Text(stringResource(Res.string.erase_strokes)) })
            Spacer(Modifier.weight(1f))
        }
        Tool.Stamp -> Text(
            stringResource(Res.string.stamp_now, settings.stamp.title),
            Modifier.weight(1f).padding(horizontal = Space.Small),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        else -> {
            if (target != null) QuickColors(annotator, state, target)
            Spacer(Modifier.weight(1f))
        }
    }
    if (target != null) StyleButton(annotator, state, target, compact)
}

@Composable
private fun StyleButton(annotator: Annotator, state: ToolState, target: StyleTarget, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(StyleIcon, stringResource(Res.string.style), { open = true }, selected = open)
        if (compact) {
            if (open) AppSheet({ open = false }, stringResource(Res.string.style)) { StylePanel(annotator, state, target) }
        } else {
            DropdownMenu(open, { open = false }) {
                Column(Modifier.width(340.dp).padding(horizontal = Space.Large)) { StylePanel(annotator, state, target) }
            }
        }
    }
}

internal val Tool.shortName: StringResource
    get() = when (this) {
        Tool.Highlight -> Res.string.tool_highlight
        Tool.Underline -> Res.string.tool_underline
        Tool.Squiggly -> Res.string.tool_squiggly
        Tool.StrikeOut -> Res.string.tool_cross_out
        Tool.Pen -> Res.string.tool_pen
        Tool.Brush -> Res.string.tool_highlighter
        Tool.Eraser -> Res.string.tool_eraser
        Tool.Line -> Res.string.tool_line
        Tool.Arrow -> Res.string.tool_arrow
        Tool.Rectangle -> Res.string.tool_box
        Tool.Ellipse -> Res.string.tool_oval
        Tool.Cloud -> Res.string.tool_cloud
        Tool.Text -> Res.string.tool_text
        Tool.Callout -> Res.string.tool_callout
        Tool.Note -> Res.string.tool_note
        Tool.Stamp -> Res.string.tool_stamp
    }

private val MAIN = listOf(Tool.Highlight, Tool.Pen, Tool.Eraser, Tool.Text, Tool.Note)

private val GROUPS = listOf(
    Res.string.group_text to listOf(Tool.Highlight, Tool.Underline, Tool.Squiggly, Tool.StrikeOut),
    Res.string.group_draw to listOf(Tool.Pen, Tool.Brush, Tool.Eraser),
    Res.string.group_shapes to listOf(Tool.Line, Tool.Arrow, Tool.Rectangle, Tool.Ellipse, Tool.Cloud),
    Res.string.group_add to listOf(Tool.Text, Tool.Callout, Tool.Note, Tool.Stamp),
)

private val ONE_ROW = 840.dp
