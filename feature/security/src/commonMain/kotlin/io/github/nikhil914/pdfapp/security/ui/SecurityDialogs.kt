package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.ToolBadge
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.CalendarDate
import io.github.nikhil914.pdfapp.domain.DatePattern
import io.github.nikhil914.pdfapp.domain.DocumentPermissions
import io.github.nikhil914.pdfapp.domain.ProtectionProblem
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.SigningIdentity
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityState
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.SigningDetails
import io.github.nikhil914.pdfapp.security.explanation
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.advanced
import io.github.nikhil914.pdfapp.security.resources.advanced_text
import io.github.nikhil914.pdfapp.security.resources.allow
import io.github.nikhil914.pdfapp.security.resources.allow_comments
import io.github.nikhil914.pdfapp.security.resources.allow_content
import io.github.nikhil914.pdfapp.security.resources.allow_copy
import io.github.nikhil914.pdfapp.security.resources.allow_forms
import io.github.nikhil914.pdfapp.security.resources.allow_pages
import io.github.nikhil914.pdfapp.security.resources.allow_print
import io.github.nikhil914.pdfapp.security.resources.attached_files
import io.github.nikhil914.pdfapp.security.resources.cancel
import io.github.nikhil914.pdfapp.security.resources.certificate_facts
import io.github.nikhil914.pdfapp.security.resources.certificate_password
import io.github.nikhil914.pdfapp.security.resources.certificate_text
import io.github.nikhil914.pdfapp.security.resources.certificate_title
import io.github.nikhil914.pdfapp.security.resources.change
import io.github.nikhil914.pdfapp.security.resources.choose_file
import io.github.nikhil914.pdfapp.security.resources.choose_look
import io.github.nikhil914.pdfapp.security.resources.choose_other_file
import io.github.nikhil914.pdfapp.security.resources.close
import io.github.nikhil914.pdfapp.security.resources.continue_signing
import io.github.nikhil914.pdfapp.security.resources.distrust
import io.github.nikhil914.pdfapp.security.resources.fact_issuer
import io.github.nikhil914.pdfapp.security.resources.fact_place
import io.github.nikhil914.pdfapp.security.resources.fact_reason
import io.github.nikhil914.pdfapp.security.resources.fact_time
import io.github.nikhil914.pdfapp.security.resources.flatten
import io.github.nikhil914.pdfapp.security.resources.flatten_text
import io.github.nikhil914.pdfapp.security.resources.flatten_title
import io.github.nikhil914.pdfapp.security.resources.go_back
import io.github.nikhil914.pdfapp.security.resources.has_scripts
import io.github.nikhil914.pdfapp.security.resources.hidden_remove
import io.github.nikhil914.pdfapp.security.resources.hidden_text
import io.github.nikhil914.pdfapp.security.resources.hidden_title
import io.github.nikhil914.pdfapp.security.resources.leftovers_more
import io.github.nikhil914.pdfapp.security.resources.leftovers_text
import io.github.nikhil914.pdfapp.security.resources.leftovers_title
import io.github.nikhil914.pdfapp.security.resources.ok
import io.github.nikhil914.pdfapp.security.resources.password_again
import io.github.nikhil914.pdfapp.security.resources.password_open
import io.github.nikhil914.pdfapp.security.resources.password_owner
import io.github.nikhil914.pdfapp.security.resources.password_show
import io.github.nikhil914.pdfapp.security.resources.passwords_differ
import io.github.nikhil914.pdfapp.security.resources.place_field
import io.github.nikhil914.pdfapp.security.resources.place_optional
import io.github.nikhil914.pdfapp.security.resources.place_outline
import io.github.nikhil914.pdfapp.security.resources.place_page
import io.github.nikhil914.pdfapp.security.resources.place_property
import io.github.nikhil914.pdfapp.security.resources.properties_title
import io.github.nikhil914.pdfapp.security.resources.property_author
import io.github.nikhil914.pdfapp.security.resources.property_creator
import io.github.nikhil914.pdfapp.security.resources.property_keywords
import io.github.nikhil914.pdfapp.security.resources.property_producer
import io.github.nikhil914.pdfapp.security.resources.property_subject
import io.github.nikhil914.pdfapp.security.resources.property_title
import io.github.nikhil914.pdfapp.security.resources.protect
import io.github.nikhil914.pdfapp.security.resources.protect_change
import io.github.nikhil914.pdfapp.security.resources.protect_remove
import io.github.nikhil914.pdfapp.security.resources.protect_replaces
import io.github.nikhil914.pdfapp.security.resources.protect_text
import io.github.nikhil914.pdfapp.security.resources.protect_title
import io.github.nikhil914.pdfapp.security.resources.protect_warning
import io.github.nikhil914.pdfapp.security.resources.reason_optional
import io.github.nikhil914.pdfapp.security.resources.redact_confirm
import io.github.nikhil914.pdfapp.security.resources.redact_text
import io.github.nikhil914.pdfapp.security.resources.redact_title
import io.github.nikhil914.pdfapp.security.resources.redact_warning
import io.github.nikhil914.pdfapp.security.resources.remove
import io.github.nikhil914.pdfapp.security.resources.reset
import io.github.nikhil914.pdfapp.security.resources.reset_text
import io.github.nikhil914.pdfapp.security.resources.reset_title
import io.github.nikhil914.pdfapp.security.resources.sign_invisibly
import io.github.nikhil914.pdfapp.security.resources.signatures_lost
import io.github.nikhil914.pdfapp.security.resources.signatures_offline
import io.github.nikhil914.pdfapp.security.resources.signatures_title
import io.github.nikhil914.pdfapp.security.resources.signing_time
import io.github.nikhil914.pdfapp.security.resources.trust
import io.github.nikhil914.pdfapp.security.resources.trust_text
import io.github.nikhil914.pdfapp.security.resources.unknown_signer
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

enum class FileKind { Picture, Certificate }

/** Lets the user choose a file on the device; null when they choose none. */
fun interface FilePicker {
    suspend fun pick(kind: FileKind): ByteArray?
}

@Composable
fun SecurityDialogs(store: SecurityStore, picker: FilePicker, compact: Boolean) {
    val state by store.state.collectAsState()
    when (state.dialog) {
        SecurityDialog.Signatures -> SignaturesDialog(store, picker, compact)
        SecurityDialog.Certificate -> CertificateDialog(store, picker)
        SecurityDialog.SignatureDetails -> SignatureDetailsDialog(store, state)
        SecurityDialog.Protection -> ProtectionDialog(store, state)
        SecurityDialog.Properties -> PropertiesDialog(store, state)
        SecurityDialog.ResetForm -> Confirmation(
            store,
            stringResource(Res.string.reset_title),
            stringResource(Res.string.reset_text),
            stringResource(Res.string.reset),
            store::resetForm,
        )
        SecurityDialog.FlattenForm -> Confirmation(
            store,
            stringResource(Res.string.flatten_title),
            stringResource(Res.string.flatten_text) + state.signatureWarning,
            stringResource(Res.string.flatten),
            store::flattenForm,
        )
        SecurityDialog.Redact -> RedactionDialog(store, state)
        SecurityDialog.Leftovers -> LeftoversDialog(store, state)
        null -> Unit
    }
    state.message?.let { message ->
        val sentence = state.sentence
        AlertDialog(
            onDismissRequest = store::dismissMessage,
            text = { Text(if (sentence == null) message else stringResource(sentence, message)) },
            confirmButton = { TextButton(store::dismissMessage) { Text(stringResource(Res.string.ok)) } },
        )
    }
}

/** What follows a warning when the document is signed. */
private val SecurityState.signatureWarning: String
    @Composable get() = if ((details?.signatures ?: 0) > 0) " " + stringResource(Res.string.signatures_lost) else ""

@Composable
private fun Confirmation(store: SecurityStore, title: String, text: String, action: String, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { Button(onConfirm) { Text(action) } },
    dismissButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.cancel)) } },
)

@Composable
private fun RedactionDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    icon = { ToolBadge(AppIcons.Redact, ToolFamily.Protect) },
    title = { Text(pluralStringResource(Res.plurals.redact_title, state.areas.size, state.areas.size)) },
    text = {
        Body {
            Text(stringResource(Res.string.redact_text))
            Banner(
                stringResource(Res.string.redact_warning) + state.signatureWarning,
                Modifier.clip(MaterialTheme.shapes.small),
                tone = Tone.Warning,
            )
        }
    },
    confirmButton = { Button(store::redact) { Text(stringResource(Res.string.redact_confirm)) } },
    dismissButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.go_back)) } },
)

@Composable
private fun Body(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun PasswordField(value: String, label: String, visible: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
    value,
    onChange,
    Modifier.fillMaxWidth(),
    label = { Text(label) },
    singleLine = true,
    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
)

@Composable
private fun Tick(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = TouchTarget).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, null)
        Text(label)
    }

@Composable
private fun CertificateDialog(store: SecurityStore, picker: FilePicker) {
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var identity by remember { mutableStateOf<SigningIdentity?>(null) }
    var problem by remember { mutableStateOf<IdentityException.Reason?>(null) }
    var reason by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    val ready = identity

    AlertDialog(
        onDismissRequest = { store.show(null) },
        title = { Text(stringResource(Res.string.certificate_title)) },
        text = {
            Body {
                if (ready == null) {
                    Text(stringResource(Res.string.certificate_text))
                    TextButton({
                        scope.launch {
                            file = picker.pick(FileKind.Certificate) ?: return@launch
                            problem = null
                        }
                    }) { Text(if (file == null) stringResource(Res.string.choose_file) else stringResource(Res.string.choose_other_file)) }
                    if (file != null) PasswordField(password, stringResource(Res.string.certificate_password), visible = false) { password = it }
                    problem?.let { Text(it.explanation, color = MaterialTheme.colorScheme.error) }
                } else {
                    Text(ready.name, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(Res.string.certificate_facts, ready.issuer, day(ready.validFrom), day(ready.validUntil)))
                    OutlinedTextField(reason, { reason = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.reason_optional)) }, singleLine = true)
                    OutlinedTextField(location, { location = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.place_optional)) }, singleLine = true)
                    Text(
                        stringResource(Res.string.signing_time),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (ready == null) {
                Button(
                    {
                        val bytes = file ?: return@Button
                        scope.launch {
                            try {
                                identity = store.openIdentity(bytes, password)
                            } catch (failure: IdentityException) {
                                problem = failure.reason
                            }
                        }
                    },
                    enabled = file != null,
                ) { Text(stringResource(Res.string.continue_signing)) }
            } else {
                val details = { SigningDetails(ready, reason.trim(), location.trim()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ store.signInvisibly(details()) }) { Text(stringResource(Res.string.sign_invisibly)) }
                    Button({ store.chooseLook(details()) }) { Text(stringResource(Res.string.choose_look)) }
                }
            }
        },
        dismissButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.cancel)) } },
    )
}

private fun day(millis: Long) = DAY_PATTERN.format(CalendarDate.ofEpochDay(millis.floorDiv(86_400_000L)))

private val DAY_PATTERN = requireNotNull(DatePattern.of("d mmm yyyy"))

@Composable
private fun SignatureDetailsDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text(stringResource(Res.string.signatures_title)) },
    text = {
        Body {
            state.reports.forEachIndexed { index, report ->
                if (index > 0) HorizontalDivider()
                SignatureDetails(store, report)
            }
            Text(
                stringResource(Res.string.signatures_offline),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    },
    confirmButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.close)) } },
)

@Composable
private fun SignatureDetails(store: SecurityStore, report: SignatureReport) {
    Text(report.signer ?: stringResource(Res.string.unknown_signer), style = MaterialTheme.typography.titleMedium)
    Text(report.explanation)
    val facts = listOfNotNull(
        report.issuer?.let { stringResource(Res.string.fact_issuer, it) },
        report.signedAt?.let { stringResource(Res.string.fact_time, it) },
        report.reason?.let { stringResource(Res.string.fact_reason, it) },
        report.location?.let { stringResource(Res.string.fact_place, it) },
    )
    for (fact in facts) Text(fact, style = MaterialTheme.typography.bodySmall)
    val certificate = report.certificate ?: return
    if (report.trusted) {
        TextButton({ store.distrust(certificate) }) { Text(stringResource(Res.string.distrust)) }
    } else if (report.state == SignatureReport.State.Intact) {
        Text(
            stringResource(Res.string.trust_text),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton({ store.trust(certificate) }) { Text(stringResource(Res.string.trust)) }
    }
}

@Composable
private fun ProtectionDialog(store: SecurityStore, state: SecurityState) {
    var open by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(DocumentPermissions()) }
    val settings = ProtectionSettings(open, owner, allowed)
    val problem = settings.problem
    // A slip that nobody sees would lock the user out.
    val mistyped = !visible && open != repeated
    val encrypted = state.details?.encrypted == true

    AlertDialog(
        onDismissRequest = { store.show(null) },
        icon = { ToolBadge(AppIcons.Protect, ToolFamily.Protect) },
        title = { Text(if (encrypted) stringResource(Res.string.protect_change) else stringResource(Res.string.protect_title)) },
        text = {
            Body {
                if (encrypted) {
                    Text(stringResource(Res.string.protect_replaces))
                    OutlinedButton(store::removeProtection) { Text(stringResource(Res.string.protect_remove)) }
                } else {
                    Text(stringResource(Res.string.protect_text))
                }
                PasswordField(open, stringResource(Res.string.password_open), visible) { open = it }
                if (!visible && open.isNotEmpty()) PasswordField(repeated, stringResource(Res.string.password_again), visible = false) { repeated = it }
                Tick(stringResource(Res.string.password_show), visible) { visible = it }
                Advanced(owner.isNotEmpty() || allowed != DocumentPermissions()) {
                    Text(
                        stringResource(Res.string.advanced_text),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    PasswordField(owner, stringResource(Res.string.password_owner), visible) { owner = it }
                    Text(stringResource(Res.string.allow), style = MaterialTheme.typography.labelLarge)
                    Tick(stringResource(Res.string.allow_print), allowed.print) { allowed = allowed.copy(print = it, printHighQuality = it) }
                    Tick(stringResource(Res.string.allow_copy), allowed.copyText) { allowed = allowed.copy(copyText = it) }
                    Tick(stringResource(Res.string.allow_comments), allowed.annotate) { allowed = allowed.copy(annotate = it) }
                    Tick(stringResource(Res.string.allow_forms), allowed.fillForms) { allowed = allowed.copy(fillForms = it) }
                    Tick(stringResource(Res.string.allow_content), allowed.changeContent) { allowed = allowed.copy(changeContent = it) }
                    Tick(stringResource(Res.string.allow_pages), allowed.organizePages) { allowed = allowed.copy(organizePages = it) }
                }
                if (problem != null && problem != ProtectionProblem.NoPassword) Text(problem.explanation, color = MaterialTheme.colorScheme.error)
                if (mistyped && repeated.isNotEmpty()) Text(stringResource(Res.string.passwords_differ), color = MaterialTheme.colorScheme.error)
                Banner(
                    stringResource(Res.string.protect_warning) + state.signatureWarning,
                    Modifier.clip(MaterialTheme.shapes.small),
                    tone = Tone.Warning,
                )
            }
        },
        confirmButton = { Button({ store.protect(settings) }, enabled = problem == null && !mistyped) { Text(stringResource(Res.string.protect)) } },
        dismissButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** What few people need, out of sight until it is asked for. @param used something in it is set */
@Composable
private fun Advanced(used: Boolean, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(used) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable(role = Role.Button) { open = !open },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.advanced), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Icon(if (open) AppIcons.ChevronUp else AppIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) content()
}

@Composable
private fun PropertiesDialog(store: SecurityStore, state: SecurityState) {
    val details = state.details ?: return
    var properties by remember { mutableStateOf(details.properties) }
    var confirming by remember { mutableStateOf(false) }

    @Composable
    fun entry(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        readOnly = !state.canChange,
    )

    if (confirming) {
        Confirmation(
            store,
            stringResource(Res.string.hidden_title),
            stringResource(Res.string.hidden_text) + state.signatureWarning,
            stringResource(Res.string.remove),
            store::removeHiddenData,
        )
        return
    }
    AlertDialog(
        onDismissRequest = { store.show(null) },
        title = { Text(stringResource(Res.string.properties_title)) },
        text = {
            Body {
                entry(stringResource(Res.string.property_title), properties.title) { properties = properties.copy(title = it) }
                entry(stringResource(Res.string.property_author), properties.author) { properties = properties.copy(author = it) }
                entry(stringResource(Res.string.property_subject), properties.subject) { properties = properties.copy(subject = it) }
                entry(stringResource(Res.string.property_keywords), properties.keywords) { properties = properties.copy(keywords = it) }
                entry(stringResource(Res.string.property_creator), properties.creator) { properties = properties.copy(creator = it) }
                entry(stringResource(Res.string.property_producer), properties.producer) { properties = properties.copy(producer = it) }
                for ((name, value) in details.otherProperties) Text("$name: $value", style = MaterialTheme.typography.bodySmall)
                if (details.attachments.isNotEmpty()) {
                    Text(stringResource(Res.string.attached_files, details.attachments.joinToString()), style = MaterialTheme.typography.bodySmall)
                }
                if (details.hasScripts) Text(stringResource(Res.string.has_scripts), style = MaterialTheme.typography.bodySmall)
                if (state.canChange) TextButton({ confirming = true }) { Text(stringResource(Res.string.hidden_remove)) }
            }
        },
        confirmButton = {
            Button({ store.setProperties(properties) }, enabled = state.canChange && properties != details.properties) { Text(stringResource(Res.string.change)) }
        },
        dismissButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.close)) } },
    )
}

@Composable
private fun LeftoversDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text(stringResource(Res.string.leftovers_title)) },
    text = {
        Body {
            Text(stringResource(Res.string.leftovers_text))
            for (leftover in state.leftovers.take(MAX_LEFTOVERS)) {
                val place = when (leftover) {
                    is RedactionLeftover.Page -> stringResource(Res.string.place_page, leftover.index + 1)
                    is RedactionLeftover.Bookmark -> stringResource(Res.string.place_outline)
                    is RedactionLeftover.Property -> stringResource(Res.string.place_property, leftover.name)
                    is RedactionLeftover.Field -> stringResource(Res.string.place_field, leftover.name)
                }
                Text("$place: ${leftover.text}", style = MaterialTheme.typography.bodyMedium)
            }
            if (state.leftovers.size > MAX_LEFTOVERS) Text(stringResource(Res.string.leftovers_more, state.leftovers.size - MAX_LEFTOVERS))
        }
    },
    confirmButton = { TextButton({ store.show(null) }) { Text(stringResource(Res.string.close)) } },
)

private const val MAX_LEFTOVERS = 30
