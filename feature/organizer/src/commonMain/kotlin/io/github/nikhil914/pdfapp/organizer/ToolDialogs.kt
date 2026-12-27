package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.PageSplit
import io.github.nikhil914.pdfapp.engine.Compression
import io.github.nikhil914.pdfapp.engine.MarkKind
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.added_items
import io.github.nikhil914.pdfapp.organizer.resources.cancel
import io.github.nikhil914.pdfapp.organizer.resources.close
import io.github.nikhil914.pdfapp.organizer.resources.compress_title
import io.github.nikhil914.pdfapp.organizer.resources.edit
import io.github.nikhil914.pdfapp.organizer.resources.kind_header
import io.github.nikhil914.pdfapp.organizer.resources.kind_picture
import io.github.nikhil914.pdfapp.organizer.resources.kind_watermark
import io.github.nikhil914.pdfapp.organizer.resources.make_smaller
import io.github.nikhil914.pdfapp.organizer.resources.on_pages
import io.github.nikhil914.pdfapp.organizer.resources.page_number
import io.github.nikhil914.pdfapp.organizer.resources.quality_dpi
import io.github.nikhil914.pdfapp.organizer.resources.quality_high
import io.github.nikhil914.pdfapp.organizer.resources.quality_medium
import io.github.nikhil914.pdfapp.organizer.resources.quality_repack
import io.github.nikhil914.pdfapp.organizer.resources.quality_same
import io.github.nikhil914.pdfapp.organizer.resources.quality_small
import io.github.nikhil914.pdfapp.organizer.resources.remove
import io.github.nikhil914.pdfapp.organizer.resources.split
import io.github.nikhil914.pdfapp.organizer.resources.split_chapters
import io.github.nikhil914.pdfapp.organizer.resources.split_count
import io.github.nikhil914.pdfapp.organizer.resources.split_count_label
import io.github.nikhil914.pdfapp.organizer.resources.split_makes
import io.github.nikhil914.pdfapp.organizer.resources.split_more
import io.github.nikhil914.pdfapp.organizer.resources.split_no_chapters
import io.github.nikhil914.pdfapp.organizer.resources.split_range_help
import io.github.nikhil914.pdfapp.organizer.resources.split_ranges
import io.github.nikhil914.pdfapp.organizer.resources.split_ranges_label
import io.github.nikhil914.pdfapp.organizer.resources.split_title
import io.github.nikhil914.pdfapp.organizer.resources.text
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private enum class SplitBy { Count, Ranges, Chapters }

@Composable
internal fun SplitDialog(store: OrganizerStore, state: OrganizerState, onDismiss: () -> Unit) {
    val pages = state.plan.size
    val chapters = remember(state.plan, state.info) { store.chapters() }
    var by by remember { mutableStateOf(if (chapters.isEmpty()) SplitBy.Count else SplitBy.Chapters) }
    var count by remember { mutableStateOf<Long?>(1) }
    var ranges by remember { mutableStateOf("") }
    val parts = when (by) {
        SplitBy.Count -> count?.let { PageSplit.every(it.toInt(), pages) }
        SplitBy.Ranges -> PageSplit.parseRanges(ranges, pages)?.let(PageSplit::byRanges)
        SplitBy.Chapters -> chapters
    }.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.split_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChoiceRow(
                    stringResource(Res.string.split_chapters),
                    by == SplitBy.Chapters,
                    if (chapters.isEmpty()) stringResource(Res.string.split_no_chapters) else null,
                    enabled = chapters.isNotEmpty(),
                ) { by = SplitBy.Chapters }
                ChoiceRow(stringResource(Res.string.split_count), by == SplitBy.Count) { by = SplitBy.Count }
                if (by == SplitBy.Count) {
                    NumberField(stringResource(Res.string.split_count_label), count, Modifier.fillMaxWidth().padding(start = 40.dp), min = 1) { count = it }
                }
                ChoiceRow(stringResource(Res.string.split_ranges), by == SplitBy.Ranges) { by = SplitBy.Ranges }
                if (by == SplitBy.Ranges) {
                    OutlinedTextField(
                        ranges,
                        { ranges = it },
                        Modifier.fillMaxWidth().padding(start = 40.dp),
                        label = { Text(stringResource(Res.string.split_ranges_label)) },
                        supportingText = { Text(stringResource(Res.string.split_range_help, pageCount(pages))) },
                        isError = ranges.isNotBlank() && parts.isEmpty(),
                        singleLine = true,
                    )
                }
                if (parts.isNotEmpty()) {
                    val names = parts.take(SHOWN_NAMES).map { "${it.name} (${pageCount(it.pages.size)})" }
                    val more = if (parts.size > SHOWN_NAMES) stringResource(Res.string.split_more, parts.size - SHOWN_NAMES) else null
                    Text(pluralStringResource(Res.plurals.split_makes, parts.size, parts.size), Modifier.padding(top = 12.dp))
                    Hint((names + listOfNotNull(more)).joinToString("\n"))
                }
            }
        },
        confirmButton = {
            Button(
                {
                    store.split(parts)
                    onDismiss()
                },
                enabled = parts.isNotEmpty(),
            ) { Text(stringResource(Res.string.split)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun CompressDialog(store: OrganizerStore, onDismiss: () -> Unit) {
    var level by remember { mutableStateOf(Compression.Medium) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.compress_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (each in Compression.entries) ChoiceRow(each.label, level == each, each.detail) { level = each }
            }
        },
        confirmButton = {
            Button({
                store.compress(level)
                onDismiss()
            }) { Text(stringResource(Res.string.make_smaller)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** What was added to the pages with this app, to edit or take off again. */
@Composable
internal fun MarksDialog(store: OrganizerStore, state: OrganizerState, onEdit: (PlacedMark) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.added_items)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (mark in state.marks) {
                    val position = store.positionOf(mark)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(mark.textBox?.text ?: mark.kind.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Hint(if (mark.pages.size == 1) stringResource(Res.string.page_number, mark.pages.first() + 1) else stringResource(Res.string.on_pages, mark.pages.size))
                        }
                        if (mark.textBox != null && position != null) TextButton({ onEdit(mark) }) { Text(stringResource(Res.string.edit)) }
                        TextButton({
                            store.removeMark(mark)
                            onDismiss()
                        }) { Text(stringResource(Res.string.remove)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

private val MarkKind.label: String
    @Composable get() = when (this) {
        MarkKind.Watermark -> stringResource(Res.string.kind_watermark)
        MarkKind.HeaderFooter -> stringResource(Res.string.kind_header)
        MarkKind.TextBox -> stringResource(Res.string.text)
        MarkKind.Picture -> stringResource(Res.string.kind_picture)
    }

private val Compression.label: String
    @Composable get() = when (this) {
        Compression.Lossless -> stringResource(Res.string.quality_same)
        Compression.High -> stringResource(Res.string.quality_high)
        Compression.Medium -> stringResource(Res.string.quality_medium)
        Compression.Small -> stringResource(Res.string.quality_small)
    }

private val Compression.detail: String
    @Composable get() = imageDpi?.let { stringResource(Res.string.quality_dpi, it) } ?: stringResource(Res.string.quality_repack)

private const val SHOWN_NAMES = 6
