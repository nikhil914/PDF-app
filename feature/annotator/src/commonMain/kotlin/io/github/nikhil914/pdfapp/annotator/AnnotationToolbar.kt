package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.editing.tools.StampChoice
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.editing.tools.ToolState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The tools, and below them the choices for the current one. */
@Composable
fun AnnotationToolbar(annotator: Annotator, modifier: Modifier = Modifier) {
    val tools = annotator.tools
    val state by tools.state.collectAsState()
    val editing by annotator.editor.state.collectAsState()
    val reading by annotator.reader.store.state.collectAsState()
    val scope = rememberCoroutineScope()

    fun pick(tool: Tool) {
        // With text selected, a text tool marks it at once.
        if (tool.marksText && reading.selection != null) {
            scope.launch { annotator.markSelection(MarkupKind.valueOf(tool.name)) }
        } else {
            tools.choose(tool.takeIf { it != state.tool })
        }
    }

    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth()) {
            val refusal = editing.stored.refusal
            if (refusal != null) {
                Text(refusal, Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(ToolIcons.Undo, editing.undoLabel?.let { "Undo: $it" } ?: "Undo", enabled = editing.canUndo && editing.canEdit) {
                    annotator.undo()
                }
                Button(ToolIcons.Redo, editing.redoLabel?.let { "Redo: $it" } ?: "Redo", enabled = editing.canRedo && editing.canEdit) {
                    annotator.redo()
                }
                Separator()
                Button(ToolIcons.Pointer, "Read and select", state.tool == null, editing.canEdit) { tools.choose(null) }
                for (group in GROUPS) {
                    for (tool in group) Button(ToolIcons[tool], tool.label, state.tool == tool, editing.canEdit) { pick(tool) }
                    if (group !== GROUPS.last()) Separator()
                }
            }
            val selected = state.selected?.let(editing.annotations::get)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Options(annotator, state, selected)
        }
    }
}

@Composable
private fun Button(icon: ImageVector, label: String, chosen: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick,
        Modifier.semantics { selected = chosen },
        enabled = enabled,
        colors = if (chosen) {
            IconButtonDefaults.iconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            IconButtonDefaults.iconButtonColors()
        },
    ) { Icon(icon, label) }
}

@Composable
private fun Separator() = VerticalDivider(
    Modifier.padding(horizontal = 4.dp).height(24.dp),
    color = MaterialTheme.colorScheme.outlineVariant,
)

/** Always there and equally tall, so that choosing something does not move the page under the pointer. */
@Composable
private fun Options(annotator: Annotator, state: ToolState, selected: PdfAnnotation?) {
    val tools = annotator.tools
    val settings = state.settings
    Row(
        Modifier.fillMaxWidth().height(52.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected == null && state.tool == null) {
            Text("Pick a tool, or choose an annotation on the page to change it.", style = MaterialTheme.typography.bodySmall)
        }
        if (selected != null) {
            Row {
                Button(ToolIcons.Comment, "Open comment") { tools.openComment(selected.id) }
                if (selected.shape is AnnotationShape.TextBox) TextButton({ tools.editText(selected) }) { Text("Edit text") }
                Button(ToolIcons.Delete, "Delete") { tools.delete(selected.id) }
            }
        }
        val tool = if (selected == null) state.tool ?: return@Row else null
        if (tool == Tool.Eraser) {
            FilterChip(!settings.eraseWholeStrokes, { tools.change(settings.copy(eraseWholeStrokes = false)) }, { Text("Rub out") })
            FilterChip(settings.eraseWholeStrokes, { tools.change(settings.copy(eraseWholeStrokes = true)) }, { Text("Whole strokes") })
            Amount("Size", settings.eraserRadius, 2f..30f, { "${(it * 2).roundToInt()} pt" }) { tools.change(settings.copy(eraserRadius = it)) }
            PenOnly(annotator, state)
            return@Row
        }
        if (tool == Tool.Stamp) {
            StampPicker(annotator, state)
            return@Row
        }
        val shape = selected?.shape
        if (shape is AnnotationShape.Other) return@Row
        val style = selected?.style ?: settings.style(tool ?: return@Row)
        val textual = tool?.hasText ?: (shape is AnnotationShape.TextBox)
        val lined = tool?.hasWidth ?: (shape !is AnnotationShape.Markup && shape !is AnnotationShape.Note && shape !is AnnotationShape.Stamp)
        val filled = tool?.hasFill ?: (shape is AnnotationShape.Box || shape is AnnotationShape.TextBox)

        if (textual) {
            val text = shape as? AnnotationShape.TextBox
            ColorButton("Text colour", text?.textColor ?: settings.textColor) { color -> color?.let { tools.setText(color = it) } }
            Amount("Text", text?.fontSize ?: settings.fontSize, 6f..72f, { "${it.roundToInt()} pt" }) { tools.setText(size = it.roundToInt().toFloat()) }
        }
        ColorButton(if (textual) "Frame colour" else "Colour", style.color) { color ->
            color?.let { tools.setStyle("color") { style -> style.copy(color = it) } }
        }
        if (filled) ColorButton("Fill colour", style.fill, optional = true) { color -> tools.setStyle("fill") { it.copy(fill = color) } }
        if (lined) {
            val range = if (tool == Tool.Brush || (shape as? AnnotationShape.Ink)?.highlighter == true) 4f..40f else if (textual) 0f..12f else 0.5f..24f
            Amount(if (textual) "Frame" else "Width", style.width, range, { "${(it * 2).roundToInt() / 2f} pt" }) { width ->
                tools.setStyle("width") { it.copy(width = (width * 2).roundToInt() / 2f) }
            }
        }
        Amount("Opacity", style.opacity, 0.1f..1f, { "${(it * 100).roundToInt()}%" }) { opacity ->
            tools.setStyle("opacity") { it.copy(opacity = (opacity * 20).roundToInt() / 20f) }
        }
        if (tool == Tool.Pen || tool == Tool.Brush) PenOnly(annotator, state)
    }
}

@Composable
private fun PenOnly(annotator: Annotator, state: ToolState) {
    val settings = state.settings
    FilterChip(settings.penOnly, { annotator.tools.change(settings.copy(penOnly = !settings.penOnly)) }, { Text("Stylus only") })
}

@Composable
private fun Amount(label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Slider(
            value.coerceIn(range),
            onChange,
            Modifier.width(120.dp).semantics { contentDescription = label },
            valueRange = range,
        )
        Text(format(value), Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ColorButton(label: String, color: PdfColor?, optional: Boolean = false, onColor: (PdfColor?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            Swatch(color, label, chosen = false) { open = true }
            DropdownMenu(open, { open = false }) {
                for (row in PALETTE.chunked(5)) {
                    Row(Modifier.padding(8.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((name, choice) in row) {
                            Swatch(choice, name, choice == color) {
                                onColor(choice)
                                open = false
                            }
                        }
                    }
                }
                if (optional) {
                    DropdownMenuItem(
                        { Text("No fill") },
                        onClick = {
                            onColor(null)
                            open = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: PdfColor?, label: String, chosen: Boolean, onClick: () -> Unit) {
    val edge = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Box(
        Modifier
            .size(28.dp)
            .background(color?.let { Color(it.red, it.green, it.blue) } ?: Color.Transparent, CircleShape)
            .border(if (chosen) 3.dp else 1.dp, edge, CircleShape)
            .clickable(onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) { if (color == null) Text("–") }
}

@Composable
private fun StampPicker(annotator: Annotator, state: ToolState) {
    val tools = annotator.tools
    val settings = state.settings
    var adding by remember { mutableStateOf(false) }
    for (choice in StampChoice.Presets + settings.ownStamps) {
        FilterChip(settings.stamp == choice, { tools.change(settings.copy(stamp = choice)) }, { Text(choice.title) })
    }
    val current = settings.stamp
    if (current in settings.ownStamps) {
        TextButton({ tools.change(settings.copy(ownStamps = settings.ownStamps - current, stamp = StampChoice.Presets[0])) }) { Text("Remove") }
    }
    TextButton({ adding = true }) { Text("New stamp") }
    if (adding) {
        NewStampDialog(onDismiss = { adding = false }) { choice ->
            adding = false
            tools.change(settings.copy(ownStamps = (settings.ownStamps + choice).distinct(), stamp = choice))
        }
    }
}

internal val PALETTE = listOf(
    "Red" to PdfColor(0xD32F2F),
    "Orange" to PdfColor(0xF57C00),
    "Yellow" to PdfColor(0xFFE24A),
    "Lime" to PdfColor(0x9BE37A),
    "Green" to PdfColor(0x2E7D32),
    "Teal" to PdfColor(0x4DD0C7),
    "Sky" to PdfColor(0x7CC4FF),
    "Blue" to PdfColor(0x1A4FBF),
    "Purple" to PdfColor(0x7B3FB5),
    "Pink" to PdfColor(0xFF8FB8),
    "Black" to PdfColor(0x000000),
    "Dark grey" to PdfColor(0x555555),
    "Grey" to PdfColor(0x9E9E9E),
    "Brown" to PdfColor(0x6D4C41),
    "White" to PdfColor(0xFFFFFF),
)

private val GROUPS = listOf(
    listOf(Tool.Highlight, Tool.Underline, Tool.Squiggly, Tool.StrikeOut),
    listOf(Tool.Pen, Tool.Brush, Tool.Eraser),
    listOf(Tool.Line, Tool.Arrow, Tool.Rectangle, Tool.Ellipse, Tool.Cloud),
    listOf(Tool.Text, Tool.Callout, Tool.Note, Tool.Stamp),
)
