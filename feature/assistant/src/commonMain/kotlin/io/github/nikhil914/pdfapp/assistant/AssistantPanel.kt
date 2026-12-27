package io.github.nikhil914.pdfapp.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.ai.AiChoice
import io.github.nikhil914.pdfapp.assist.AnswerPart
import io.github.nikhil914.pdfapp.assistant.resources.Res
import io.github.nikhil914.pdfapp.assistant.resources.ai_settings
import io.github.nikhil914.pdfapp.assistant.resources.ask_ai
import io.github.nikhil914.pdfapp.assistant.resources.cancel
import io.github.nikhil914.pdfapp.assistant.resources.check_pages
import io.github.nikhil914.pdfapp.assistant.resources.clear_conversation
import io.github.nikhil914.pdfapp.assistant.resources.close_panel
import io.github.nikhil914.pdfapp.assistant.resources.consent_always
import io.github.nikhil914.pdfapp.assistant.resources.consent_no
import io.github.nikhil914.pdfapp.assistant.resources.consent_once
import io.github.nikhil914.pdfapp.assistant.resources.consent_text
import io.github.nikhil914.pdfapp.assistant.resources.consent_title
import io.github.nikhil914.pdfapp.assistant.resources.copy
import io.github.nikhil914.pdfapp.assistant.resources.introduction
import io.github.nikhil914.pdfapp.assistant.resources.introduction_terms
import io.github.nikhil914.pdfapp.assistant.resources.no_page_marks
import io.github.nikhil914.pdfapp.assistant.resources.on_this_computer
import io.github.nikhil914.pdfapp.assistant.resources.page_number
import io.github.nikhil914.pdfapp.assistant.resources.pages_label
import io.github.nikhil914.pdfapp.assistant.resources.pages_read
import io.github.nikhil914.pdfapp.assistant.resources.pages_title
import io.github.nikhil914.pdfapp.assistant.resources.question_hint
import io.github.nikhil914.pdfapp.assistant.resources.reading
import io.github.nikhil914.pdfapp.assistant.resources.reading_part
import io.github.nikhil914.pdfapp.assistant.resources.send
import io.github.nikhil914.pdfapp.assistant.resources.set_up
import io.github.nikhil914.pdfapp.assistant.resources.some_pages
import io.github.nikhil914.pdfapp.assistant.resources.stop
import io.github.nikhil914.pdfapp.assistant.resources.summarize
import io.github.nikhil914.pdfapp.assistant.resources.whole_document
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Questions about the open document and their answers. */
@Composable
fun AssistantPanel(
    store: AssistantStore,
    name: String,
    pageCount: Int,
    currentPage: Int,
    onPage: (Int) -> Unit,
    onCopy: (String) -> Unit,
    onOpenUri: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by store.state.collectAsState()
    val settings by store.connections.settings.collectAsState()
    val choice = settings.choice
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.ask_ai), style = MaterialTheme.typography.titleMedium)
                    if (choice != null) {
                        Text(
                            "${choice.model} · ${if (choice.staysHere) stringResource(Res.string.on_this_computer) else choice.service.label}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.turns.isNotEmpty()) IconButton(store::clear) { Icon(Icons.Default.Delete, stringResource(Res.string.clear_conversation)) }
                IconButton({ store.setUp(true) }) { Icon(Icons.Default.Settings, stringResource(Res.string.ai_settings)) }
                IconButton(store::toggle) { Icon(Icons.Default.Close, stringResource(Res.string.close_panel)) }
            }
            if (choice == null) {
                Introduction { store.setUp(true) }
            } else {
                Conversation(store, state, pageCount, currentPage, onPage, onCopy, Modifier.weight(1f))
                state.consent?.let { Consent(it, name, store) }
                QuestionField(state.running, store::ask, store::stop)
            }
        }
    }
    if (state.settingUp) AssistantSetup(store.connections, onOpenUri) { store.setUp(false) }
}

@Composable
private fun Introduction(onSetUp: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.introduction))
        Text(
            stringResource(Res.string.introduction_terms),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onSetUp) { Text(stringResource(Res.string.set_up)) }
    }
}

@Composable
private fun Conversation(
    store: AssistantStore,
    state: AssistantState,
    pageCount: Int,
    currentPage: Int,
    onPage: (Int) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier,
) {
    val list = rememberLazyListState()
    LaunchedEffect(state.turns.size) { if (state.turns.isNotEmpty()) list.animateScrollToItem(state.turns.size - 1) }
    LazyColumn(modifier.fillMaxWidth(), list, PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(state.turns, key = { it.id }) { TurnRow(it, it.running && state.consent == null, pageCount, onPage, onCopy) }
        if (!state.running) item("start") { Suggestions(store, pageCount, currentPage) }
    }
}

@Composable
private fun Suggestions(store: AssistantStore, pageCount: Int, currentPage: Int) {
    var choosing by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(Res.string.summarize), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({ store.summarize(0 until pageCount) }) { Text(stringResource(Res.string.whole_document)) }
        if (pageCount > 1) {
            OutlinedButton({ store.summarize(currentPage..currentPage) }) { Text(stringResource(Res.string.page_number, currentPage + 1)) }
            OutlinedButton({ choosing = true }) { Text(stringResource(Res.string.some_pages)) }
        }
    }
    if (choosing) {
        PagesDialog(pageCount, { choosing = false }) {
            choosing = false
            store.summarize(it)
        }
    }
}

@Composable
private fun PagesDialog(pageCount: Int, onDismiss: () -> Unit, onPages: (IntRange) -> Unit) {
    var text by remember { mutableStateOf("") }
    val pages = pageRange(text, pageCount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.pages_title)) },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                label = { Text(stringResource(Res.string.pages_label, pageCount)) },
                singleLine = true,
                isError = text.isNotEmpty() && pages == null,
            )
        },
        confirmButton = { TextButton({ pages?.let(onPages) }, enabled = pages != null) { Text(stringResource(Res.string.summarize)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun TurnRow(turn: Turn, working: Boolean, pageCount: Int, onPage: (Int) -> Unit, onCopy: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            turn.question,
            Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)).padding(12.dp, 8.dp),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (turn.answer.isNotEmpty()) {
            val color = MaterialTheme.colorScheme.primary
            Text(remember(turn.answer, color) { answerText(turn.answer, color, onPage) }, style = MaterialTheme.typography.bodyMedium)
        } else if (working) {
            Text(
                turn.progress?.let { stringResource(Res.string.reading_part, it.step, it.steps) } ?: stringResource(Res.string.reading),
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        turn.problem?.let { Text(it.explanation, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!turn.running && turn.answer.isNotEmpty()) {
            if (turn.pages == null && turn.pagesRead.size < pageCount) {
                Note(pluralStringResource(Res.plurals.pages_read, turn.pagesRead.size, turn.pagesRead.size, pageCount))
            }
            if (turn.answer.none { it is AnswerPart.Source } && turn.pagesRead.size in 1..MAX_LINKS) {
                // Small models often leave the page marks out.
                val color = MaterialTheme.colorScheme.primary
                val read = listOf(AnswerPart.Text(stringResource(Res.string.no_page_marks))) + turn.pagesRead.map(AnswerPart::Source)
                Text(answerText(read, color, onPage), style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.check_pages),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton({ onCopy(plainText(turn.answer)) }) { Text(stringResource(Res.string.copy)) }
            }
        }
    }
}

private const val MAX_LINKS = 10

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Consent(choice: AiChoice, name: String, store: AssistantStore) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(16.dp, 8.dp)) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text(stringResource(Res.string.consent_title, name, choice.destination), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(Res.string.consent_text),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton({ store.agree(always = false) }) { Text(stringResource(Res.string.consent_once)) }
            TextButton({ store.agree(always = true) }) { Text(stringResource(Res.string.consent_always)) }
            TextButton(store::decline) { Text(stringResource(Res.string.consent_no)) }
        }
    }
}

@Composable
private fun QuestionField(running: Boolean, onAsk: (String) -> Unit, onStop: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val send = {
        if (!running && text.isNotBlank()) {
            onAsk(text)
            text = ""
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 4.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            text,
            { text = it },
            Modifier.weight(1f).onPreviewKeyEvent { event ->
                val enter = (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed
                if (enter && event.type == KeyEventType.KeyDown) send()
                enter
            },
            placeholder = { Text(stringResource(Res.string.question_hint)) },
            maxLines = 5,
        )
        if (running) {
            TextButton(onStop) { Text(stringResource(Res.string.stop)) }
        } else {
            IconButton(send, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(Res.string.send)) }
        }
    }
}
