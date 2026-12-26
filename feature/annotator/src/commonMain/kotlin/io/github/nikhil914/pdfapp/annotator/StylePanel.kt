package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.black
import io.github.nikhil914.pdfapp.annotator.resources.blue
import io.github.nikhil914.pdfapp.annotator.resources.brown
import io.github.nikhil914.pdfapp.annotator.resources.colour
import io.github.nikhil914.pdfapp.annotator.resources.dark_grey
import io.github.nikhil914.pdfapp.annotator.resources.eraser_size
import io.github.nikhil914.pdfapp.annotator.resources.fill_colour
import io.github.nikhil914.pdfapp.annotator.resources.frame_colour
import io.github.nikhil914.pdfapp.annotator.resources.frame_width
import io.github.nikhil914.pdfapp.annotator.resources.green
import io.github.nikhil914.pdfapp.annotator.resources.grey
import io.github.nikhil914.pdfapp.annotator.resources.lime
import io.github.nikhil914.pdfapp.annotator.resources.new_stamp
import io.github.nikhil914.pdfapp.annotator.resources.no_fill
import io.github.nikhil914.pdfapp.annotator.resources.opacity
import io.github.nikhil914.pdfapp.annotator.resources.orange
import io.github.nikhil914.pdfapp.annotator.resources.own_colour
import io.github.nikhil914.pdfapp.annotator.resources.pink
import io.github.nikhil914.pdfapp.annotator.resources.purple
import io.github.nikhil914.pdfapp.annotator.resources.red
import io.github.nikhil914.pdfapp.annotator.resources.remove_stamp
import io.github.nikhil914.pdfapp.annotator.resources.sky
import io.github.nikhil914.pdfapp.annotator.resources.stylus_only
import io.github.nikhil914.pdfapp.annotator.resources.teal
import io.github.nikhil914.pdfapp.annotator.resources.text_colour
import io.github.nikhil914.pdfapp.annotator.resources.text_size
import io.github.nikhil914.pdfapp.annotator.resources.white
import io.github.nikhil914.pdfapp.annotator.resources.width
import io.github.nikhil914.pdfapp.annotator.resources.yellow
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.designsystem.lineIcon
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.editing.tools.AnnotationTools
import io.github.nikhil914.pdfapp.editing.tools.StampChoice
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.editing.tools.ToolState
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** What can be styled about the chosen tool, or about the chosen annotation, and how it looks now. */
internal class StyleTarget(
    val tool: Tool?,
    val style: AnnotationStyle,
    val textual: Boolean,
    val lined: Boolean,
    val filled: Boolean,
    val textColor: PdfColor,
    val fontSize: Float,
    val widths: ClosedFloatingPointRange<Float>,
) {
    /** The colour that matters most: that of the words where there are any. */
    val color: PdfColor get() = if (textual) textColor else style.color

    companion object {
        /** Null when nothing is chosen, or something without a style of its own. */
        fun of(state: ToolState, selected: PdfAnnotation?): StyleTarget? {
            val settings = state.settings
            val tool = if (selected == null) state.tool ?: return null else null
            val shape = selected?.shape
            if (shape is AnnotationShape.Other) return null
            val text = shape as? AnnotationShape.TextBox
            val textual = tool?.hasText ?: (text != null)
            val brush = tool == Tool.Brush || (shape as? AnnotationShape.Ink)?.highlighter == true
            return StyleTarget(
                tool = tool,
                style = selected?.style ?: settings.style(tool ?: return null),
                textual = textual,
                lined = tool?.hasWidth ?: (shape !is AnnotationShape.Markup && shape !is AnnotationShape.Note && shape !is AnnotationShape.Stamp),
                filled = tool?.hasFill ?: (shape is AnnotationShape.Box || text != null),
                textColor = text?.textColor ?: settings.textColor,
                fontSize = text?.fontSize ?: settings.fontSize,
                widths = if (brush) 4f..40f else if (textual) 0f..12f else 0.5f..24f,
            )
        }
    }
}

/** The colours used most with the tool, one press away. */
@Composable
internal fun QuickColors(annotator: Annotator, state: ToolState, target: StyleTarget) {
    val usual = if (target.tool == Tool.Highlight || target.tool == Tool.Brush) MARKER_COLORS else INK_COLORS
    val colors = remember(usual, target.color, state.settings.recentColors) {
        val own = (listOf(target.color) + state.settings.recentColors).firstOrNull { it !in usual }
        if (own == null) usual else usual.dropLast(1) + own
    }
    for (color in colors) Swatch(color, color.name(), color == target.color) { annotator.tools.setMainColor(target, color) }
}

private fun AnnotationTools.setMainColor(target: StyleTarget, color: PdfColor) {
    if (target.textual) setText(color = color) else setStyle("color") { it.copy(color = color) }
    remember(color)
}

/** Colours used last come first in the panel and are offered beside the tools. */
private fun AnnotationTools.remember(color: PdfColor) {
    val settings = state.value.settings
    change(settings.copy(recentColors = (listOf(color) + settings.recentColors).distinct().take(MAX_RECENT)))
}

/** Every choice for the current tool or annotation. */
@Composable
internal fun StylePanel(annotator: Annotator, state: ToolState, target: StyleTarget) {
    val tools = annotator.tools
    val settings = state.settings
    val style = target.style
    Column(Modifier.padding(vertical = Space.Small), verticalArrangement = Arrangement.spacedBy(Space.Medium)) {
        if (target.tool == Tool.Stamp) return@Column Stamps(annotator, state)
        if (target.tool == Tool.Eraser) {
            Amount(stringResource(Res.string.eraser_size), settings.eraserRadius, 2f..30f, { "${(it * 2).roundToInt()} pt" }) {
                tools.change(settings.copy(eraserRadius = it))
            }
            return@Column StylusOnly(annotator, state)
        }
        if (target.textual) {
            Palette(stringResource(Res.string.text_colour), target.textColor) { tools.setMainColor(target, it) }
            Amount(stringResource(Res.string.text_size), target.fontSize, 6f..72f, { "${it.roundToInt()} pt" }) {
                tools.setText(size = it.roundToInt().toFloat())
            }
        }
        Palette(stringResource(if (target.textual) Res.string.frame_colour else Res.string.colour), style.color) { color ->
            tools.setStyle("color") { it.copy(color = color) }
            tools.remember(color)
        }
        if (target.lined) {
            LinePreview(style)
            Amount(stringResource(if (target.textual) Res.string.frame_width else Res.string.width), style.width, target.widths, { "${(it * 2).roundToInt() / 2f} pt" }) { width ->
                tools.setStyle("width") { it.copy(width = (width * 2).roundToInt() / 2f) }
            }
        }
        if (target.filled) {
            Palette(stringResource(Res.string.fill_colour), style.fill, onNone = { tools.setStyle("fill") { it.copy(fill = null) } }) { color ->
                tools.setStyle("fill") { it.copy(fill = color) }
            }
        }
        Amount(stringResource(Res.string.opacity), style.opacity, 0.1f..1f, { "${(it * 100).roundToInt()}%" }) { opacity ->
            tools.setStyle("opacity") { it.copy(opacity = (opacity * 20).roundToInt() / 20f) }
        }
        if (target.tool == Tool.Pen || target.tool == Tool.Brush) StylusOnly(annotator, state)
    }
}

/** A line as the tool would draw it. */
@Composable
private fun LinePreview(style: AnnotationStyle) {
    val color = Color(style.color.red, style.color.green, style.color.blue, style.opacity)
    val shape = MaterialTheme.shapes.small
    Canvas(Modifier.fillMaxWidth().height(56.dp).clip(shape).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
        val inset = 28.dp.toPx()
        if (style.width > 0f) {
            drawLine(color, Offset(inset, size.height / 2), Offset(size.width - inset, size.height / 2), style.width.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun StylusOnly(annotator: Annotator, state: ToolState) {
    val settings = state.settings
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TouchTarget)
            .toggleable(settings.penOnly, role = Role.Switch) { annotator.tools.change(settings.copy(penOnly = it)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.stylus_only), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(settings.penOnly, onCheckedChange = null)
    }
}

@Composable
private fun Amount(label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(format(value), style = MaterialTheme.typography.labelLarge)
        }
        Slider(value.coerceIn(range), onChange, Modifier.fillMaxWidth().semantics { contentDescription = label }, valueRange = range)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Palette(label: String, chosen: PdfColor?, onNone: (() -> Unit)? = null, onColor: (PdfColor) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        FlowRow(maxItemsInEachRow = 6) {
            for ((name, color) in PALETTE) Swatch(color, stringResource(name), color == chosen) { onColor(color) }
        }
        if (onNone != null) FilterChip(chosen == null, onNone, { Text(stringResource(Res.string.no_fill)) })
    }
}

/** A round sample of [color]. The chosen one has a ring and a tick. */
@Composable
internal fun Swatch(color: PdfColor, label: String, chosen: Boolean, onClick: () -> Unit) {
    val shown = Color(color.red, color.green, color.blue)
    Box(
        Modifier
            .size(TouchTarget)
            .clip(CircleShape)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (chosen) Box(Modifier.size(38.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
        Box(Modifier.size(28.dp).background(shown, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape), Alignment.Center) {
            if (chosen) Icon(AppIcons.Check, null, Modifier.size(18.dp), tint = if (shown.luminance() > 0.4f) Color.Black else Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stamps(annotator: Annotator, state: ToolState) {
    val tools = annotator.tools
    val settings = state.settings
    var adding by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
        for (choice in StampChoice.Presets + settings.ownStamps) {
            FilterChip(settings.stamp == choice, { tools.change(settings.copy(stamp = choice)) }, { Text(choice.title) })
        }
    }
    Row {
        TextButton({ adding = true }) { Text(stringResource(Res.string.new_stamp)) }
        val current = settings.stamp
        if (current in settings.ownStamps) {
            TextButton({ tools.change(settings.copy(ownStamps = settings.ownStamps - current, stamp = StampChoice.Presets[0])) }) {
                Text(stringResource(Res.string.remove_stamp))
            }
        }
    }
    if (adding) {
        NewStampDialog(onDismiss = { adding = false }) { choice ->
            adding = false
            tools.change(settings.copy(ownStamps = (settings.ownStamps + choice).distinct(), stamp = choice))
        }
    }
}

@Composable
private fun PdfColor.name(): String = stringResource(PALETTE.firstOrNull { it.second == this }?.first ?: Res.string.own_colour)

internal val PALETTE = listOf(
    Res.string.red to PdfColor(0xD32F2F),
    Res.string.orange to PdfColor(0xF57C00),
    Res.string.yellow to PdfColor(0xFFE24A),
    Res.string.lime to PdfColor(0x9BE37A),
    Res.string.green to PdfColor(0x2E7D32),
    Res.string.teal to PdfColor(0x4DD0C7),
    Res.string.sky to PdfColor(0x7CC4FF),
    Res.string.blue to PdfColor(0x1A4FBF),
    Res.string.purple to PdfColor(0x7B3FB5),
    Res.string.pink to PdfColor(0xFF8FB8),
    Res.string.black to PdfColor(0x000000),
    Res.string.dark_grey to PdfColor(0x555555),
    Res.string.grey to PdfColor(0x9E9E9E),
    Res.string.brown to PdfColor(0x6D4C41),
    Res.string.white to PdfColor(0xFFFFFF),
)

private val MARKER_COLORS = listOf(PdfColor(0xFFE24A), PdfColor(0x9BE37A), PdfColor(0x7CC4FF), PdfColor(0xFF8FB8), PdfColor(0xF57C00))
private val INK_COLORS = listOf(PdfColor(0x000000), PdfColor(0x1A4FBF), PdfColor(0xD32F2F), PdfColor(0x2E7D32), PdfColor(0xF57C00))

internal val MoreIcon = lineIcon("more-tools", "M4 4H10V10H4Z M14 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M7 14L10.5 20H3.5Z M17 14V20 M14 17H20")
internal val StyleIcon = lineIcon("style", "M4 6H20", heavy = "M4 17.5H20")
private const val MAX_RECENT = 5
