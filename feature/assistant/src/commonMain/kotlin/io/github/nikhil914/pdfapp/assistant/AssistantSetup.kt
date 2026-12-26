package io.github.nikhil914.pdfapp.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.ai.AiChoice
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.AiModel
import io.github.nikhil914.pdfapp.ai.AiService
import io.github.nikhil914.pdfapp.assist.AssistException
import kotlinx.coroutines.launch

/** Choosing a service, entering its key and picking a model. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantSetup(connections: AiConnections, onOpenUri: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf(connections.settings.value.choice ?: AiChoice()) }
    var key by remember { mutableStateOf("") }
    var context by remember { mutableStateOf(choice.contextTokens.toString()) }
    var stored by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<AiModel>>(emptyList()) }
    var listOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var warned by remember { mutableStateOf(false) }
    val settings by connections.settings.collectAsState()
    val contextTokens = context.toIntOrNull()?.takeIf { it in 2_000..2_000_000 }

    LaunchedEffect(choice.host) { stored = connections.hasKey(choice) }

    fun work(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = null
            try {
                block()
            } catch (failure: AssistException) {
                message = failure.message
            } finally {
                busy = false
            }
        }
    }

    fun choose(service: AiService) {
        val used = connections.settings.value.choice
        choice = used?.takeIf { it.service == service } ?: AiChoice(service)
        context = choice.contextTokens.toString()
        key = ""
        models = emptyList()
        message = null
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("AI settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (service in connections.services) {
                        FilterChip(choice.service == service, { choose(service) }, { Text(service.label) }, enabled = !busy)
                    }
                }
                Hint(
                    when (choice.service) {
                        AiService.OnDevice -> "For a model you run yourself, with Ollama or LM Studio for example. Text stays on this computer."
                        AiService.Other -> "For any service that works like OpenAI's chat completions."
                        else -> "You need a developer account with credit at ${choice.service.label}. A chat subscription does not include a key."
                    },
                )
                if (choice.service.hasOwnAddress) {
                    OutlinedTextField(
                        choice.address,
                        {
                            choice = choice.copy(address = it.trim())
                            models = emptyList()
                        },
                        Modifier.fillMaxWidth(),
                        label = { Text("Address") },
                        supportingText = { Text(choice.addressProblem ?: "Usually ends in /v1") },
                        isError = choice.address.isNotEmpty() && choice.addressProblem != null,
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    key,
                    { key = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(if (choice.service.needsKey) "Your key" else "Key, if it needs one") },
                    placeholder = { if (stored) Text("Stored. Enter another to replace it.") },
                    supportingText = { if (stored) Text("A key for ${choice.host} is stored.") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                FlowRow {
                    choice.service.keyPage?.let { page -> TextButton({ onOpenUri(page) }) { Text("Get a key") } }
                    if (stored) {
                        TextButton(
                            {
                                work {
                                    connections.forget(choice)
                                    stored = false
                                    key = ""
                                }
                            },
                            enabled = !busy,
                        ) { Text("Remove key") }
                    }
                    if (choice.host in settings.trustedHosts) {
                        TextButton({ work { connections.askAgain(choice.host) } }, enabled = !busy) { Text("Ask before sending again") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        choice.model,
                        { choice = choice.copy(model = it.trim()) },
                        Modifier.weight(1f),
                        label = { Text("Model") },
                        singleLine = true,
                    )
                    Box {
                        TextButton(
                            {
                                work {
                                    models = connections.models(choice, key)
                                    if (choice.model.isEmpty() && choice.service == AiService.Claude) choice = choice.copy(model = models.first().id)
                                    listOpen = true
                                }
                            },
                            enabled = !busy,
                        ) { Text(if (busy) "Loading…" else "Show models") }
                        DropdownMenu(listOpen, { listOpen = false }, Modifier.heightIn(max = 320.dp)) {
                            for (model in models) {
                                DropdownMenuItem(
                                    { Text(model.label) },
                                    {
                                        choice = choice.copy(model = model.id)
                                        listOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
                if (choice.service.hasOwnAddress) {
                    OutlinedTextField(
                        context,
                        { context = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("Context length in tokens") },
                        supportingText = { Text("As set in the server. With a larger one, more pages are read at once.") },
                        isError = contextTokens == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    if (warned) {
                        onClose()
                    } else {
                        work {
                            val warning = connections.use(choice.copy(contextTokens = contextTokens ?: AiChoice.SMALL_CONTEXT), key)
                            if (warning == null) onClose()
                            warned = warning != null
                            message = warning
                        }
                    }
                },
                enabled = !busy && (contextTokens != null || !choice.service.hasOwnAddress),
            ) { Text(if (warned) "OK" else "Save") }
        },
        dismissButton = { if (!warned) TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
