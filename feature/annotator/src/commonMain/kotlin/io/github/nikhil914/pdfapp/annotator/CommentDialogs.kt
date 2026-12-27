package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.black
import io.github.nikhil914.pdfapp.annotator.resources.blue
import io.github.nikhil914.pdfapp.annotator.resources.green
import io.github.nikhil914.pdfapp.annotator.resources.red
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.editing.exchange.label
import io.github.nikhil914.pdfapp.editing.tools.StampChoice
import io.github.nikhil914.pdfapp.editing.tools.TextRequest
import org.jetbrains.compose.resources.stringResource

/** The dialogs the tools ask for. */
@Composable
internal fun AnnotationDialogs(annotator: Annotator) {
    val tools = annotator.tools
    val state by tools.state.collectAsState()
    val editing by annotator.editor.state.collectAsState()
    state.textRequest?.let { TextDialog(it, tools::submitText, tools::cancelText) }
    state.open?.let(editing.annotations::get)?.let { CommentDialog(annotator, it) }
}

@Composable
private fun TextDialog(request: TextRequest, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember(request) { mutableStateOf(request.annotation.contents) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(request.annotation.shape.label) },
        text = {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Text") }, minLines = 3, maxLines = 10)
        },
        confirmButton = { TextButton({ onSubmit(text) }, enabled = !request.isNew || text.isNotBlank()) { Text(if (request.isNew) "Add" else "Save") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun CommentDialog(annotator: Annotator, item: PdfAnnotation) {
    val tools = annotator.tools
    // The words of a text box are on the page and are edited there.
    val onPage = item.shape is AnnotationShape.TextBox
    var text by remember(item.id) { mutableStateOf(item.contents) }
    var reply by remember(item.id) { mutableStateOf("") }

    fun keep() {
        if (!onPage) tools.setComment(item.id, text)
        tools.reply(item.id, reply)
        tools.openComment(null)
    }

    AlertDialog(
        onDismissRequest = ::keep,
        title = {
            Column {
                Text(item.shape.label)
                Text(byline(annotator, item.author, item.createdAt), style = MaterialTheme.typography.bodySmall)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                if (onPage) Text(item.contents) else OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Comment") }, minLines = 2)
                for (answer in item.replies) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(byline(annotator, answer.author, answer.createdAt), style = MaterialTheme.typography.labelMedium)
                            Text(answer.text, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton({ tools.deleteReply(item.id, answer.id) }) { Text("Delete") }
                    }
                }
                OutlinedTextField(reply, { reply = it }, Modifier.fillMaxWidth(), label = { Text("Reply") })
            }
        },
        confirmButton = { TextButton(::keep) { Text("Done") } },
        dismissButton = { TextButton({ tools.delete(item.id) }) { Text("Delete ${item.shape.label.lowercase()}") } },
    )
}

internal fun byline(annotator: Annotator, author: String, time: Long): String =
    listOf(author, if (time == 0L) "" else annotator.formatDate(time)).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { "Unknown author" }

@Composable
internal fun NewStampDialog(onDismiss: () -> Unit, onAdd: (StampChoice) -> Unit) {
    var title by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(PALETTE.first()) }
    var signed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New stamp") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Words on the stamp") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (choice in PALETTE.filter { it.first in STAMP_COLORS }) FilterChip(color == choice, { color = choice }, { Text(stringResource(choice.first)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(signed, { signed = it })
                    Text("Add my name and the date")
                }
            }
        },
        confirmButton = {
            TextButton({ onAdd(StampChoice(title.trim(), color.second, signed)) }, enabled = title.isNotBlank()) { Text("Add") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private val STAMP_COLORS = setOf(Res.string.red, Res.string.green, Res.string.blue, Res.string.black)
