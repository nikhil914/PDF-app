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
        title = { Text("Split into files") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChoiceRow(
                    "By chapter",
                    by == SplitBy.Chapters,
                    if (chapters.isEmpty()) "This document has no table of contents." else null,
                    enabled = chapters.isNotEmpty(),
                ) { by = SplitBy.Chapters }
                ChoiceRow("Every few pages", by == SplitBy.Count) { by = SplitBy.Count }
                if (by == SplitBy.Count) {
                    NumberField("Pages in each file", count, Modifier.fillMaxWidth().padding(start = 40.dp), min = 1) { count = it }
                }
                ChoiceRow("By page range", by == SplitBy.Ranges) { by = SplitBy.Ranges }
                if (by == SplitBy.Ranges) {
                    OutlinedTextField(
                        ranges,
                        { ranges = it },
                        Modifier.fillMaxWidth().padding(start = 40.dp),
                        label = { Text("Such as 1-3, 5, 8-") },
                        supportingText = { Text("Each range becomes one file. The document has ${pageCount(pages)}.") },
                        isError = ranges.isNotBlank() && parts.isEmpty(),
                        singleLine = true,
                    )
                }
                if (parts.isNotEmpty()) {
                    val names = parts.take(SHOWN_NAMES).joinToString("\n") { "${it.name} (${pageCount(it.pages.size)})" }
                    val more = if (parts.size > SHOWN_NAMES) "\nand ${parts.size - SHOWN_NAMES} more" else ""
                    Text(if (parts.size == 1) "Makes 1 file:" else "Makes ${parts.size} files:", Modifier.padding(top = 12.dp))
                    Hint(names + more)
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
            ) { Text("Split") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun CompressDialog(store: OrganizerStore, onDismiss: () -> Unit) {
    var level by remember { mutableStateOf(Compression.Medium) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Make the file smaller") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (each in Compression.entries) ChoiceRow(each.label, level == each, each.detail) { level = each }
            }
        },
        confirmButton = {
            Button({
                store.compress(level)
                onDismiss()
            }) { Text("Make smaller") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** What was added to the pages with this app, to edit or take off again. */
@Composable
internal fun MarksDialog(store: OrganizerStore, state: OrganizerState, onEdit: (PlacedMark) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Added items") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (mark in state.marks) {
                    val position = store.positionOf(mark)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(mark.textBox?.text ?: mark.kind.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Hint(if (mark.pages.size == 1) "Page ${mark.pages.first() + 1}" else "On ${mark.pages.size} pages")
                        }
                        if (mark.textBox != null && position != null) TextButton({ onEdit(mark) }) { Text("Edit") }
                        TextButton({
                            store.removeMark(mark)
                            onDismiss()
                        }) { Text("Remove") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

private val MarkKind.label: String
    get() = when (this) {
        MarkKind.Watermark -> "Watermark"
        MarkKind.HeaderFooter -> "Header or footer"
        MarkKind.TextBox -> "Text"
        MarkKind.Picture -> "Picture"
    }

private val Compression.label: String
    get() = when (this) {
        Compression.Lossless -> "Same quality"
        Compression.High -> "High quality"
        Compression.Medium -> "Medium quality"
        Compression.Small -> "Smallest"
    }

private val Compression.detail: String
    get() = imageDpi?.let { "Pictures are reduced to $it dots per inch." } ?: "Only repacks the file. Pictures stay as they are."

private const val SHOWN_NAMES = 6
