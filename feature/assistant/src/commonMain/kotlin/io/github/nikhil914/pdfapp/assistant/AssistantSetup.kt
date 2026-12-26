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
import io.github.nikhil914.pdfapp.assist.AssistProblem
import io.github.nikhil914.pdfapp.assistant.resources.Res
import io.github.nikhil914.pdfapp.assistant.resources.address
import io.github.nikhil914.pdfapp.assistant.resources.address_help
import io.github.nikhil914.pdfapp.assistant.resources.ai_settings
import io.github.nikhil914.pdfapp.assistant.resources.ask_again
import io.github.nikhil914.pdfapp.assistant.resources.cancel
import io.github.nikhil914.pdfapp.assistant.resources.context_help
import io.github.nikhil914.pdfapp.assistant.resources.context_length
import io.github.nikhil914.pdfapp.assistant.resources.help_on_device
import io.github.nikhil914.pdfapp.assistant.resources.help_other
import io.github.nikhil914.pdfapp.assistant.resources.help_service
import io.github.nikhil914.pdfapp.assistant.resources.key
import io.github.nikhil914.pdfapp.assistant.resources.key_get
import io.github.nikhil914.pdfapp.assistant.resources.key_optional
import io.github.nikhil914.pdfapp.assistant.resources.key_remove
import io.github.nikhil914.pdfapp.assistant.resources.key_replace
import io.github.nikhil914.pdfapp.assistant.resources.key_stored_for
import io.github.nikhil914.pdfapp.assistant.resources.loading
import io.github.nikhil914.pdfapp.assistant.resources.model
import io.github.nikhil914.pdfapp.assistant.resources.ok
import io.github.nikhil914.pdfapp.assistant.resources.save
import io.github.nikhil914.pdfapp.assistant.resources.show_models
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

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
    var message by remember { mutableStateOf<AssistProblem?>(null) }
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
                message = failure.problem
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
        title = { Text(stringResource(Res.string.ai_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (service in connections.services) {
                        FilterChip(choice.service == service, { choose(service) }, { Text(service.label) }, enabled = !busy)
                    }
                }
                Hint(
                    when (choice.service) {
                        AiService.OnDevice -> stringResource(Res.string.help_on_device)
                        AiService.Other -> stringResource(Res.string.help_other)
                        else -> stringResource(Res.string.help_service, choice.service.label)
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
                        label = { Text(stringResource(Res.string.address)) },
                        supportingText = { Text(choice.addressProblem?.explanation ?: stringResource(Res.string.address_help)) },
                        isError = choice.address.isNotEmpty() && choice.addressProblem != null,
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    key,
                    { key = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(if (choice.service.needsKey) stringResource(Res.string.key) else stringResource(Res.string.key_optional)) },
                    placeholder = { if (stored) Text(stringResource(Res.string.key_replace)) },
                    supportingText = { if (stored) Text(stringResource(Res.string.key_stored_for, choice.host)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                FlowRow {
                    choice.service.keyPage?.let { page -> TextButton({ onOpenUri(page) }) { Text(stringResource(Res.string.key_get)) } }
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
                        ) { Text(stringResource(Res.string.key_remove)) }
                    }
                    if (choice.host in settings.trustedHosts) {
                        TextButton({ work { connections.askAgain(choice.host) } }, enabled = !busy) { Text(stringResource(Res.string.ask_again)) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        choice.model,
                        { choice = choice.copy(model = it.trim()) },
                        Modifier.weight(1f),
                        label = { Text(stringResource(Res.string.model)) },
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
                        ) { Text(if (busy) stringResource(Res.string.loading) else stringResource(Res.string.show_models)) }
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
                        label = { Text(stringResource(Res.string.context_length)) },
                        supportingText = { Text(stringResource(Res.string.context_help)) },
                        isError = contextTokens == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                message?.let { Text(it.explanation, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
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
            ) { Text(if (warned) stringResource(Res.string.ok) else stringResource(Res.string.save)) }
        },
        dismissButton = { if (!warned) TextButton(onClose) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
