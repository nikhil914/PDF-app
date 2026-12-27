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
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.add
import io.github.nikhil914.pdfapp.organizer.resources.after
import io.github.nikhil914.pdfapp.organizer.resources.angle
import io.github.nikhil914.pdfapp.organizer.resources.bates_numbers
import io.github.nikhil914.pdfapp.organizer.resources.before
import io.github.nikhil914.pdfapp.organizer.resources.behind
import io.github.nikhil914.pdfapp.organizer.resources.bottom
import io.github.nikhil914.pdfapp.organizer.resources.bottom_centre
import io.github.nikhil914.pdfapp.organizer.resources.bottom_left
import io.github.nikhil914.pdfapp.organizer.resources.bottom_right
import io.github.nikhil914.pdfapp.organizer.resources.centre
import io.github.nikhil914.pdfapp.organizer.resources.change
import io.github.nikhil914.pdfapp.organizer.resources.crop
import io.github.nikhil914.pdfapp.organizer.resources.crop_help
import io.github.nikhil914.pdfapp.organizer.resources.crop_several
import io.github.nikhil914.pdfapp.organizer.resources.crop_warning
import io.github.nikhil914.pdfapp.organizer.resources.crop_whole
import io.github.nikhil914.pdfapp.organizer.resources.date
import io.github.nikhil914.pdfapp.organizer.resources.degrees
import io.github.nikhil914.pdfapp.organizer.resources.digits
import io.github.nikhil914.pdfapp.organizer.resources.edge_distance
import io.github.nikhil914.pdfapp.organizer.resources.first_number
import io.github.nikhil914.pdfapp.organizer.resources.first_page_number
import io.github.nikhil914.pdfapp.organizer.resources.header_title
import io.github.nikhil914.pdfapp.organizer.resources.insert_into
import io.github.nikhil914.pdfapp.organizer.resources.left
import io.github.nikhil914.pdfapp.organizer.resources.opacity
import io.github.nikhil914.pdfapp.organizer.resources.page_numbers
import io.github.nikhil914.pdfapp.organizer.resources.percent
import io.github.nikhil914.pdfapp.organizer.resources.picture_help
import io.github.nikhil914.pdfapp.organizer.resources.picture_title
import io.github.nikhil914.pdfapp.organizer.resources.points
import io.github.nikhil914.pdfapp.organizer.resources.right
import io.github.nikhil914.pdfapp.organizer.resources.text
import io.github.nikhil914.pdfapp.organizer.resources.text_edit_title
import io.github.nikhil914.pdfapp.organizer.resources.text_help
import io.github.nikhil914.pdfapp.organizer.resources.text_title
import io.github.nikhil914.pdfapp.organizer.resources.token_bates
import io.github.nikhil914.pdfapp.organizer.resources.token_file
import io.github.nikhil914.pdfapp.organizer.resources.token_page
import io.github.nikhil914.pdfapp.organizer.resources.token_pages
import io.github.nikhil914.pdfapp.organizer.resources.top
import io.github.nikhil914.pdfapp.organizer.resources.top_centre
import io.github.nikhil914.pdfapp.organizer.resources.top_left
import io.github.nikhil914.pdfapp.organizer.resources.top_right
import io.github.nikhil914.pdfapp.organizer.resources.watermark_example
import io.github.nikhil914.pdfapp.organizer.resources.watermark_title
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CropPane(store: OrganizerStore, state: OrganizerState, thumbnails: Thumbnails, onDone: () -> Unit) {
    val page = remember { state.selectedPages.first() }
    val whole = page.copy(crop = PageMargins())
    val start = remember { CropFrame(whole.displaySize, page.crop.turned(page.quarterTurns)) }
    var frame by remember { mutableStateOf(start) }
    val color = MaterialTheme.colorScheme.primary

    ToolPane(
        title = stringResource(Res.string.crop),
        confirm = stringResource(Res.string.crop),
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
        Hint(stringResource(Res.string.crop_help))
        val margins = frame.margins

        @Composable
        fun Edge(label: String, value: Float, modifier: Modifier, change: (Float) -> PageMargins) =
            NumberField(label, value.roundToLong(), modifier) { typed ->
                val next = change((typed ?: 0).toFloat())
                if (next.fits(frame.page)) frame = frame.copy(margins = next)
            }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Edge(stringResource(Res.string.left), margins.left, Modifier.weight(1f)) { margins.copy(left = it) }
            Edge(stringResource(Res.string.right), margins.right, Modifier.weight(1f)) { margins.copy(right = it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Edge(stringResource(Res.string.top), margins.top, Modifier.weight(1f)) { margins.copy(top = it) }
            Edge(stringResource(Res.string.bottom), margins.bottom, Modifier.weight(1f)) { margins.copy(bottom = it) }
        }
        TextButton({ frame = frame.copy(margins = PageMargins()) }, enabled = !margins.isEmpty) { Text(stringResource(Res.string.crop_whole)) }
        if (state.selection.size > 1) {
            Hint(stringResource(Res.string.crop_several, state.selection.size))
        }
        Hint(stringResource(Res.string.crop_warning))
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
        confirm = if (old == null) stringResource(Res.string.add) else stringResource(Res.string.change),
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
    val example = stringResource(Res.string.watermark_example)
    var mark by remember(example) { mutableStateOf(PageMark.Watermark(example)) }
    MarkPane(stringResource(Res.string.watermark_title), store, state, mark.takeIf { it.text.isNotBlank() }, onDone = onDone) {
        OutlinedTextField(mark.text, { mark = mark.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.text)) }, singleLine = true)
        StyleSettings(mark.style, 12f..200f) { mark = mark.copy(style = it) }
        LabeledSlider(stringResource(Res.string.angle), stringResource(Res.string.degrees, mark.degrees.roundToInt()), mark.degrees, -90f..90f) {
            mark = mark.copy(degrees = (it / 5).roundToInt() * 5f)
        }
        CheckRow(stringResource(Res.string.behind), mark.behind) { mark = mark.copy(behind = it) }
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

    MarkPane(stringResource(Res.string.header_title), store, state, mark, shown, onDone = onDone) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SuggestionChip({ texts = mapOf(HeaderSlot.BottomCenter to "{page} / {pages}") }, { Text(stringResource(Res.string.page_numbers)) })
            SuggestionChip({ texts = mapOf(HeaderSlot.BottomRight to "{bates}") }, { Text(stringResource(Res.string.bates_numbers)) })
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
        Hint(stringResource(Res.string.insert_into, slot.label))
        for (row in TOKENS.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, token) in row) {
                    SuggestionChip({ texts = texts + (slot to texts[slot].orEmpty() + token) }, { Text(stringResource(label)) })
                }
            }
        }
        if ("{page" in used) NumberField(stringResource(Res.string.first_page_number), first, Modifier.fillMaxWidth()) { first = it }
        if ("{bates}" in used) {
            Heading(stringResource(Res.string.bates_numbers))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(prefix, { prefix = it }, Modifier.weight(1f), label = { Text(stringResource(Res.string.before)) }, singleLine = true)
                OutlinedTextField(suffix, { suffix = it }, Modifier.weight(1f), label = { Text(stringResource(Res.string.after)) }, singleLine = true)
            }
            NumberField(stringResource(Res.string.first_number), firstBates, Modifier.fillMaxWidth()) { firstBates = it }
            LabeledSlider(stringResource(Res.string.digits), "${digits.roundToInt()}", digits, 3f..12f) { digits = it.roundToInt().toFloat() }
        }
        if ("{date}" in used) {
            OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.date)) }, singleLine = true)
        }
        StyleSettings(style, 6f..24f) { style = it }
        LabeledSlider(stringResource(Res.string.edge_distance), stringResource(Res.string.points, margin.roundToInt()), margin, 8f..90f) { margin = it.roundToInt().toFloat() }
    }
}

@Composable
internal fun TextBoxPane(store: OrganizerStore, state: OrganizerState, old: PlacedMark?, onDone: () -> Unit) {
    val position = remember { old?.let(store::positionOf) ?: state.targets.first() }
    val page = state.plan.pages[position].displaySize
    val example = stringResource(Res.string.text)
    var mark by remember(example) {
        val width = minOf(240f, page.width * 0.6f)
        mutableStateOf(old?.textBox ?: PageMark.TextBox(example, (page.width - width) / 2, page.height / 3, width))
    }
    // The letters are drawn by the preview; this only sizes the frame around them.
    val lines = MarkText.wrap(mark.text, mark.width) { it.length * mark.style.size * 0.5f }.size
    val box = ViewRect(mark.left, mark.top, mark.left + mark.width, mark.top + lines * mark.style.size * 1.2f)

    MarkPane(
        title = if (old == null) stringResource(Res.string.text_title) else stringResource(Res.string.text_edit_title),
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
        OutlinedTextField(mark.text, { mark = mark.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.text)) }, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (align in MarkAlign.entries) FilterChip(mark.align == align, { mark = mark.copy(align = align) }, { Text(align.label) })
        }
        StyleSettings(mark.style, 6f..96f) { mark = mark.copy(style = it) }
        Hint(stringResource(Res.string.text_help))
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
        title = stringResource(Res.string.picture_title),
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
        LabeledSlider(stringResource(Res.string.opacity), stringResource(Res.string.percent, (opacity * 100).roundToInt()), opacity, 0.05f..1f) { opacity = it }
        Hint(stringResource(Res.string.picture_help))
    }
}

private val HeaderSlot.label: String
    @Composable get() = when (this) {
        HeaderSlot.TopLeft -> stringResource(Res.string.top_left)
        HeaderSlot.TopCenter -> stringResource(Res.string.top_centre)
        HeaderSlot.TopRight -> stringResource(Res.string.top_right)
        HeaderSlot.BottomLeft -> stringResource(Res.string.bottom_left)
        HeaderSlot.BottomCenter -> stringResource(Res.string.bottom_centre)
        HeaderSlot.BottomRight -> stringResource(Res.string.bottom_right)
    }

private val MarkAlign.label: String
    @Composable get() = when (this) {
        MarkAlign.Start -> stringResource(Res.string.left)
        MarkAlign.Center -> stringResource(Res.string.centre)
        MarkAlign.End -> stringResource(Res.string.right)
    }

private val TOKENS = listOf(
    Res.string.token_page to "{page}",
    Res.string.token_pages to "{pages}",
    Res.string.token_bates to "{bates}",
    Res.string.date to "{date}",
    Res.string.token_file to "{file}",
)
private val GRIP = 20.dp
private const val MIN_BOX = 24f
