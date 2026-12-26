package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.MarkStyle
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.bold
import io.github.nikhil914.pdfapp.organizer.resources.cancel
import io.github.nikhil914.pdfapp.organizer.resources.color_black
import io.github.nikhil914.pdfapp.organizer.resources.color_blue
import io.github.nikhil914.pdfapp.organizer.resources.color_green
import io.github.nikhil914.pdfapp.organizer.resources.color_grey
import io.github.nikhil914.pdfapp.organizer.resources.color_orange
import io.github.nikhil914.pdfapp.organizer.resources.color_red
import io.github.nikhil914.pdfapp.organizer.resources.color_white
import io.github.nikhil914.pdfapp.organizer.resources.opacity
import io.github.nikhil914.pdfapp.organizer.resources.page_preview
import io.github.nikhil914.pdfapp.organizer.resources.page_unreadable
import io.github.nikhil914.pdfapp.organizer.resources.percent
import io.github.nikhil914.pdfapp.organizer.resources.points
import io.github.nikhil914.pdfapp.organizer.resources.size
import io.github.nikhil914.pdfapp.organizer.resources.target_all
import io.github.nikhil914.pdfapp.organizer.resources.target_one
import io.github.nikhil914.pdfapp.organizer.resources.target_some
import io.github.nikhil914.pdfapp.reader.toImageBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A tool that covers the organizer: a page to look at beside its settings, or above them on a phone. */
@Composable
internal fun ToolPane(
    title: String,
    confirm: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    preview: @Composable (Modifier) -> Unit,
    settings: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
                Button(onConfirm, Modifier.padding(start = 8.dp), enabled = enabled) { Text(confirm) }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val scroll = rememberScrollState()
                val spacing = Arrangement.spacedBy(12.dp)
                val stage = Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                if (maxWidth < WIDE) {
                    Column {
                        preview(stage.weight(1f).fillMaxWidth())
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(16.dp), spacing, content = settings)
                    }
                } else {
                    Row {
                        preview(stage.weight(1f).fillMaxHeight())
                        Column(Modifier.width(SETTINGS_WIDTH).fillMaxHeight().verticalScroll(scroll).padding(16.dp), spacing, content = settings)
                    }
                }
            }
        }
    }
}

/**
 * Page [position] of the plan with [mark] drawn on it the way it will be written. [overlay] is laid
 * over the page and gets the pixels per point.
 */
@Composable
internal fun MarkPreview(
    store: OrganizerStore,
    position: Int,
    page: PdfPageSize,
    mark: PageMark?,
    modifier: Modifier,
    without: PlacedMark? = null,
    overlay: @Composable BoxScope.(scale: Float) -> Unit = {},
) {
    var file by remember { mutableStateOf<DocumentFile?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    suspend fun attempt(block: suspend () -> Unit) {
        problem = try {
            block()
            null
        } catch (failure: PageEditException) {
            failure.explain()
        } catch (_: PdfOpenException) {
            getString(Res.string.page_unreadable)
        }
    }
    LaunchedEffect(position, without) { attempt { file = store.singlePage(position, without) } }
    LaunchedEffect(file, mark) {
        val source = file ?: return@LaunchedEffect
        // Typing and dragging change the mark faster than it can be drawn.
        if (image != null) delay(DRAW_PAUSE)
        attempt {
            val raster = store.preview(source, mark, PREVIEW_EDGE)
            image = withContext(Dispatchers.Default) { raster.toImageBitmap() }
        }
    }

    Column(modifier) {
        PageStage(page, Modifier.weight(1f).fillMaxWidth()) { scale ->
            image?.let { Image(it, stringResource(Res.string.page_preview, position + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            overlay(scale)
        }
        problem?.let {
            Text(it, Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A white sheet with the shape of [page], as large as fits. [content] gets the pixels per point. */
@Composable
internal fun PageStage(page: PdfPageSize, modifier: Modifier, content: @Composable BoxScope.(scale: Float) -> Unit) {
    Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier
                .aspectRatio(page.width / page.height)
                .background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            content(constraints.maxWidth / page.width)
        }
    }
}

/** A frame that is moved by dragging inside it and resized from its lower right corner. */
@Composable
internal fun MovableFrame(
    box: ViewRect,
    page: PdfPageSize,
    scale: Float,
    resize: (box: ViewRect, dx: Float, dy: Float) -> ViewRect,
    onChange: (ViewRect) -> Unit,
) {
    val density = LocalDensity.current
    val color = MaterialTheme.colorScheme.primary
    val latest by rememberUpdatedState(box)
    val change by rememberUpdatedState(onChange)
    val resized by rememberUpdatedState(resize)

    fun at(x: Float, y: Float) = IntOffset((x * scale).roundToInt(), (y * scale).roundToInt())

    Box(
        Modifier
            .offset { at(latest.left, latest.top) }
            .size(with(density) { (box.width * scale).toDp() }, with(density) { (box.height * scale).toDp() })
            .border(1.dp, color)
            .pointerInput(page, scale) {
                detectDragGestures { event, by ->
                    event.consume()
                    change(latest.movedWithin(page, by / scale))
                }
            },
    )
    Box(
        Modifier
            .offset { at(latest.right, latest.bottom) - IntOffset(HANDLE.roundToPx() / 2, HANDLE.roundToPx() / 2) }
            .size(HANDLE)
            .pointerInput(page, scale) {
                detectDragGestures { event, by ->
                    event.consume()
                    change(resized(latest, by.x / scale, by.y / scale))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
    }
}

private fun ViewRect.movedWithin(page: PdfPageSize, by: Offset): ViewRect {
    val x = by.x.coerceIn(minOf(-left, 0f), maxOf(page.width - right, 0f))
    val y = by.y.coerceIn(minOf(-top, 0f), maxOf(page.height - bottom, 0f))
    return ViewRect(left + x, top + y, right + x, bottom + y)
}

@Composable
internal fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
internal fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Says which pages a tool changes. */
@Composable
internal fun TargetHint(state: OrganizerState) = Hint(
    when {
        state.selection.isEmpty() -> stringResource(Res.string.target_all)
        state.targets.size == 1 -> stringResource(Res.string.target_one)
        else -> stringResource(Res.string.target_some, state.targets.size)
    },
)

@Composable
internal fun LabeledSlider(label: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(shown, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value, onChange, Modifier.semantics { contentDescription = label }, valueRange = range)
    }
}

@Composable
internal fun StyleSettings(style: MarkStyle, sizes: ClosedFloatingPointRange<Float>, onChange: (MarkStyle) -> Unit) {
    LabeledSlider(stringResource(Res.string.size), stringResource(Res.string.points, style.size.roundToInt()), style.size, sizes) { onChange(style.copy(size = it.roundToInt().toFloat())) }
    LabeledSlider(stringResource(Res.string.opacity), stringResource(Res.string.percent, (style.opacity * 100).roundToInt()), style.opacity, 0.05f..1f) { onChange(style.copy(opacity = it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, color) in COLORS) {
            val chosen = style.color == color
            val colorName = stringResource(name)
            Box(
                Modifier
                    .size(32.dp)
                    .border(if (chosen) 3.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .padding(5.dp)
                    .background(Color(0xFF000000 or color.toLong()), CircleShape)
                    .clickable { onChange(style.copy(color = color)) }
                    .semantics {
                        contentDescription = colorName
                        selected = chosen
                    },
            )
        }
    }
    CheckRow(stringResource(Res.string.bold), style.bold) { onChange(style.copy(bold = it)) }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(label)
    }
}

@Composable
internal fun ChoiceRow(label: String, chosen: Boolean, detail: String? = null, enabled: Boolean = true, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = onChoose).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(chosen, onClick = null, Modifier.padding(horizontal = 8.dp), enabled = enabled)
        Column {
            Text(label)
            detail?.let { Hint(it) }
        }
    }
}

/** A field for a whole number of at least [min]. While the text is not one, [onChange] gets null. */
@Composable
internal fun NumberField(label: String, value: Long?, modifier: Modifier = Modifier, min: Long = 0, onChange: (Long?) -> Unit) {
    var text by remember { mutableStateOf(value?.toString().orEmpty()) }
    if (value != null && text.toLongOrNull() != value) text = value.toString()
    OutlinedTextField(
        text,
        { typed ->
            text = typed.filter(Char::isDigit).take(MAX_DIGITS)
            onChange(text.toLongOrNull()?.takeIf { it >= min })
        },
        modifier,
        label = { Text(label) },
        isError = value == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

private val COLORS = listOf(
    Res.string.color_black to 0x000000,
    Res.string.color_grey to 0x808080,
    Res.string.color_red to 0xC62828,
    Res.string.color_blue to 0x1565C0,
    Res.string.color_green to 0x2E7D32,
    Res.string.color_orange to 0xE65100,
    Res.string.color_white to 0xFFFFFF,
)
private val WIDE = 720.dp
private val SETTINGS_WIDTH = 340.dp
private val HANDLE = 32.dp
private const val DRAW_PAUSE = 200L
private const val PREVIEW_EDGE = 1400
private const val MAX_DIGITS = 9
