package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.Bates
import io.github.nikhil914.pdfapp.domain.HeaderSlot
import io.github.nikhil914.pdfapp.domain.MarkAlign
import io.github.nikhil914.pdfapp.domain.MarkStyle
import io.github.nikhil914.pdfapp.domain.MarkText
import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.PlacedMark
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
internal fun CropPane(store: OrganizerStore, state: OrganizerState, thumbnails: Thumbnails, onDone: () -> Unit) {
    val page = remember { state.selectedPages.first() }
    val whole = page.copy(crop = PageMargins())
    val start = remember { CropFrame(whole.displaySize, page.crop.turned(page.quarterTurns)) }
    var frame by remember { mutableStateOf(start) }
    val color = MaterialTheme.colorScheme.primary

    ToolPane(
        title = "Crop",
        confirm = "Crop",
        enabled = frame.margins.fits(frame.page),
        onConfirm = {
            store.crop(frame.margins)
            onDone()
        },
        onDismiss = onDone,
        preview = { modifier ->
            PageStage(whole.displaySize, modifier) { scale ->
                UncroppedPage(page, thumbnails, Modifier.fillMaxSize())
                Canvas(
                    Modifier.fillMaxSize().pointerInput(scale) {
                        var grip: CropGrip? = null
                        detectDragGestures(
                            onDragStart = { grip = frame.grip(it.x / scale, it.y / scale, GRIP.toPx() / scale) },
                        ) { change, by ->
                            change.consume()
                            grip?.let { frame = frame.drag(it, by.x / scale, by.y / scale) }
                        }
                    },
                ) { drawCrop(frame, scale, color) }
            }
        },
    ) {
        Hint("Drag the edges, or type how many points to cut off. One point is 1/72 inch.")
        val margins = frame.margins

        @Composable
        fun Edge(label: String, value: Float, modifier: Modifier, change: (Float) -> PageMargins) =
            NumberField(label, value.roundToLong(), modifier) { typed ->
                val next = change((typed ?: 0).toFloat())
                if (next.fits(frame.page)) frame = frame.copy(margins = next)
            }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Edge("Left", margins.left, Modifier.weight(1f)) { margins.copy(left = it) }
            Edge("Right", margins.right, Modifier.weight(1f)) { margins.copy(right = it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Edge("Top", margins.top, Modifier.weight(1f)) { margins.copy(top = it) }
            Edge("Bottom", margins.bottom, Modifier.weight(1f)) { margins.copy(bottom = it) }
        }
        TextButton({ frame = frame.copy(margins = PageMargins()) }, enabled = !margins.isEmpty) { Text("Show the whole page") }
        if (state.selection.size > 1) {
            Hint("The same edges are cut from all ${state.selection.size} selected pages. Pages too small for that stay as they are.")
        }
        Hint("Cropping hides the edges. What they hold stays in the file, so do not use this to remove private text.")
    }
}

private fun DrawScope.drawCrop(frame: CropFrame, scale: Float, color: Color) {
    val left = frame.margins.left * scale
    val top = frame.margins.top * scale
    val right = size.width - frame.margins.right * scale
    val bottom = size.height - frame.margins.bottom * scale
    val shade = Color.Black.copy(alpha = 0.45f)
    drawRect(shade, Offset.Zero, Size(size.width, top))
    drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
    drawRect(shade, Offset(0f, top), Size(left, bottom - top))
    drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
    drawRect(color, Offset(left, top), Size(right - left, bottom - top), style = Stroke(2.dp.toPx()))
    for (x in listOf(left, (left + right) / 2, right)) for (y in listOf(top, (top + bottom) / 2, bottom)) {
        if (x != (left + right) / 2 || y != (top + bottom) / 2) drawCircle(color, 5.dp.toPx(), Offset(x, y))
    }
}

/** What the panes that add a mark share: the page to try it on, and adding it. */
@Composable
private fun MarkPane(
    title: String,
    store: OrganizerStore,
    state: OrganizerState,
    mark: PageMark?,
    shown: PageMark? = mark,
    position: Int = state.targets.first(),
    old: PlacedMark? = null,
    onDone: () -> Unit,
    overlay: @Composable (page: PdfPageSize, scale: Float) -> Unit = { _, _ -> },
    settings: @Composable () -> Unit,
) {
    val page = state.plan.pages[position].displaySize
    ToolPane(
        title = title,
        confirm = if (old == null) "Add" else "Change",
        enabled = mark != null,
        onConfirm = {
            if (mark != null) {
                if (old == null) store.addMark(title, mark) else store.changeMark(title, old, mark)
                onDone()
            }
        },
        onDismiss = onDone,
        preview = { modifier -> MarkPreview(store, position, page, shown, modifier, old) { scale -> overlay(page, scale) } },
    ) {
        settings()
        if (old == null) TargetHint(state)
    }
}

@Composable
internal fun WatermarkPane(store: OrganizerStore, state: OrganizerState, onDone: () -> Unit) {
    var mark by remember { mutableStateOf(PageMark.Watermark("CONFIDENTIAL")) }
    MarkPane("Add watermark", store, state, mark.takeIf { it.text.isNotBlank() }, onDone = onDone) {
        OutlinedTextField(mark.text, { mark = mark.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text("Text") }, singleLine = true)
        StyleSettings(mark.style, 12f..200f) { mark = mark.copy(style = it) }
        LabeledSlider("Angle", "${mark.degrees.roundToInt()}°", mark.degrees, -90f..90f) {
            mark = mark.copy(degrees = (it / 5).roundToInt() * 5f)
        }
        CheckRow("Behind the page's own content", mark.behind) { mark = mark.copy(behind = it) }
    }
}

@Composable
internal fun HeaderFooterPane(store: OrganizerStore, state: OrganizerState, onDone: () -> Unit) {
    var texts by remember { mutableStateOf(mapOf(HeaderSlot.BottomCenter to "{page} / {pages}")) }
    var slot by remember { mutableStateOf(HeaderSlot.BottomCenter) }
    var style by remember { mutableStateOf(MarkStyle(size = 10f)) }
    var margin by remember { mutableStateOf(28f) }
    var first by remember { mutableStateOf<Long?>(1) }
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var digits by remember { mutableStateOf(6f) }
    var firstBates by remember { mutableStateOf<Long?>(1) }
    var date by remember { mutableStateOf(store.today()) }

    val used = texts.values.joinToString(" ")
    val written = texts.filterValues { it.isNotBlank() }
    val firstPage = first
    val firstStamp = firstBates
    val mark = if (written.isEmpty() || firstPage == null || firstStamp == null) {
        null
    } else {
        PageMark.HeaderFooter(
            texts = written,
            style = style,
            margin = margin,
            firstNumber = firstPage.toInt(),
            bates = Bates(prefix, suffix, digits.roundToInt(), firstStamp),
            date = date,
            fileName = store.fileName,
        )
    }
    // The preview holds one page, so it is told which number that page gets.
    val shown = mark?.copy(texts = mark.texts.mapValues { (_, text) -> MarkText.expand(text, mark, 0, state.targets.size) })

    MarkPane("Add header or footer", store, state, mark, shown, onDone = onDone) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SuggestionChip({ texts = mapOf(HeaderSlot.BottomCenter to "{page} / {pages}") }, { Text("Page numbers") })
            SuggestionChip({ texts = mapOf(HeaderSlot.BottomRight to "{bates}") }, { Text("Bates numbers") })
        }
        for (each in HeaderSlot.entries) {
            OutlinedTextField(
                texts[each].orEmpty(),
                { texts = texts + (each to it.replace('\n', ' ')) },
                Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) slot = each },
                label = { Text(each.label) },
                singleLine = true,
            )
        }
        Hint("Insert into: ${slot.label.lowercase()}")
        for (row in TOKENS.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, token) in row) {
                    SuggestionChip({ texts = texts + (slot to texts[slot].orEmpty() + token) }, { Text(label) })
                }
            }
        }
        if ("{page" in used) NumberField("First page number", first, Modifier.fillMaxWidth()) { first = it }
        if ("{bates}" in used) {
            Heading("Bates numbers")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(prefix, { prefix = it }, Modifier.weight(1f), label = { Text("Before") }, singleLine = true)
                OutlinedTextField(suffix, { suffix = it }, Modifier.weight(1f), label = { Text("After") }, singleLine = true)
            }
            NumberField("First number", firstBates, Modifier.fillMaxWidth()) { firstBates = it }
            LabeledSlider("Digits", "${digits.roundToInt()}", digits, 3f..12f) { digits = it.roundToInt().toFloat() }
        }
        if ("{date}" in used) {
            OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text("Date") }, singleLine = true)
        }
        StyleSettings(style, 6f..24f) { style = it }
        LabeledSlider("Distance from the edge", "${margin.roundToInt()} pt", margin, 8f..90f) { margin = it.roundToInt().toFloat() }
    }
}

@Composable
internal fun TextBoxPane(store: OrganizerStore, state: OrganizerState, old: PlacedMark?, onDone: () -> Unit) {
    val position = remember { old?.let(store::positionOf) ?: state.targets.first() }
    val page = state.plan.pages[position].displaySize
    var mark by remember {
        val width = minOf(240f, page.width * 0.6f)
        mutableStateOf(old?.textBox ?: PageMark.TextBox("Text", (page.width - width) / 2, page.height / 3, width))
    }
    // The letters are drawn by the preview; this only sizes the frame around them.
    val lines = MarkText.wrap(mark.text, mark.width) { it.length * mark.style.size * 0.5f }.size
    val box = ViewRect(mark.left, mark.top, mark.left + mark.width, mark.top + lines * mark.style.size * 1.2f)

    MarkPane(
        title = if (old == null) "Add text" else "Edit text",
        store = store,
        state = state,
        mark = mark.takeIf { it.text.isNotBlank() },
        position = position,
        old = old,
        onDone = onDone,
        overlay = { size, scale ->
            MovableFrame(
                box = box,
                page = size,
                scale = scale,
                resize = { from, dx, _ -> from.copy(right = (from.right + dx).coerceIn(from.left + MIN_BOX, maxOf(from.left + MIN_BOX, size.width))) },
                onChange = { mark = mark.copy(left = it.left, top = it.top, width = it.width) },
            )
        },
    ) {
        OutlinedTextField(mark.text, { mark = mark.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text("Text") }, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (align in MarkAlign.entries) FilterChip(mark.align == align, { mark = mark.copy(align = align) }, { Text(align.label) })
        }
        StyleSettings(mark.style, 6f..96f) { mark = mark.copy(style = it) }
        Hint("Drag the frame on the page to move it, and its corner to change its width.")
    }
}

@Composable
internal fun PicturePane(store: OrganizerStore, state: OrganizerState, picture: ChosenPicture, onDone: () -> Unit) {
    val first = state.plan.pages[state.targets.first()].displaySize
    val shape = picture.pixels.height / picture.pixels.width
    var box by remember {
        val width = minOf(first.width / 2, first.height / 2 / shape)
        val left = (first.width - width) / 2
        val top = (first.height - width * shape) / 2
        mutableStateOf(ViewRect(left, top, left + width, top + width * shape))
    }
    var opacity by remember { mutableStateOf(1f) }
    val mark = remember(box, opacity) { PageMark.Picture(picture.bytes, box, opacity) }

    MarkPane(
        title = "Add picture",
        store = store,
        state = state,
        mark = mark,
        onDone = onDone,
        overlay = { page, scale ->
            MovableFrame(
                box = box,
                page = page,
                scale = scale,
                resize = { from, dx, dy ->
                    val limit = minOf(page.width - from.left, (page.height - from.top) / shape)
                    val width = (from.width + maxOf(dx, dy / shape)).coerceIn(minOf(MIN_BOX, limit), limit)
                    from.copy(right = from.left + width, bottom = from.top + width * shape)
                },
                onChange = { box = it },
            )
        },
    ) {
        LabeledSlider("Opacity", "${(opacity * 100).roundToInt()}%", opacity, 0.05f..1f) { opacity = it }
        Hint("Drag the picture to move it, and its corner to change its size.")
    }
}

private val HeaderSlot.label: String
    get() = when (this) {
        HeaderSlot.TopLeft -> "Top left"
        HeaderSlot.TopCenter -> "Top centre"
        HeaderSlot.TopRight -> "Top right"
        HeaderSlot.BottomLeft -> "Bottom left"
        HeaderSlot.BottomCenter -> "Bottom centre"
        HeaderSlot.BottomRight -> "Bottom right"
    }

private val MarkAlign.label: String
    get() = when (this) {
        MarkAlign.Start -> "Left"
        MarkAlign.Center -> "Centre"
        MarkAlign.End -> "Right"
    }

private val TOKENS = listOf(
    "Page" to "{page}",
    "Page count" to "{pages}",
    "Bates" to "{bates}",
    "Date" to "{date}",
    "File name" to "{file}",
)
private val GRIP = 20.dp
private const val MIN_BOX = 24f
