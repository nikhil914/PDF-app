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
import kotlinx.coroutines.launch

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
            "Reset the form?",
            "Every field goes back to the value it had when the form was made. You can undo this.",
            "Reset",
            store::resetForm,
        )
        SecurityDialog.FlattenForm -> Confirmation(
            store,
            "Flatten the form?",
            "The values become part of the pages and can no longer be edited as fields. You can undo this until you close the document." +
                state.signatureWarning,
            "Flatten",
            store::flattenForm,
        )
        SecurityDialog.Redact -> RedactionDialog(store, state)
        SecurityDialog.Leftovers -> LeftoversDialog(store, state)
        null -> Unit
    }
    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = store::dismissMessage,
            text = { Text(message) },
            confirmButton = { TextButton(store::dismissMessage) { Text("OK") } },
        )
    }
}

private val SecurityState.signatureWarning: String
    get() = if ((details?.signatures ?: 0) > 0) " The digital signatures in this document will no longer be valid." else ""

@Composable
private fun Confirmation(store: SecurityStore, title: String, text: String, action: String, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { Button(onConfirm) { Text(action) } },
    dismissButton = { TextButton({ store.show(null) }) { Text("Cancel") } },
)

@Composable
private fun RedactionDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    icon = { ToolBadge(AppIcons.Redact, ToolFamily.Protect) },
    title = { Text("Redact ${if (state.areas.size == 1) "1 area" else "${state.areas.size} areas"}?") },
    text = {
        Body {
            Text("Text, drawings and parts of pictures in the marked areas are taken out of the document, not just covered.")
            Banner(
                "This cannot be undone, and neither can any earlier step. Your file changes when you save. " +
                    "Save under a new name to keep the original." + state.signatureWarning,
                Modifier.clip(MaterialTheme.shapes.small),
                tone = Tone.Warning,
            )
        }
    },
    confirmButton = { Button(store::redact) { Text("Redact for good") } },
    dismissButton = { TextButton({ store.show(null) }) { Text("Go back") } },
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
    var problem by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    val ready = identity

    AlertDialog(
        onDismissRequest = { store.show(null) },
        title = { Text("Sign with a certificate") },
        text = {
            Body {
                if (ready == null) {
                    Text("Choose the certificate file you sign with (.p12 or .pfx) and enter its password. Neither is stored.")
                    TextButton({
                        scope.launch {
                            file = picker.pick(FileKind.Certificate) ?: return@launch
                            problem = null
                        }
                    }) { Text(if (file == null) "Choose a file…" else "Choose another file…") }
                    if (file != null) PasswordField(password, "Password of the file", visible = false) { password = it }
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                } else {
                    Text(ready.name, style = MaterialTheme.typography.titleMedium)
                    Text("Issued by ${ready.issuer}. Valid from ${day(ready.validFrom)} to ${day(ready.validUntil)}.")
                    OutlinedTextField(reason, { reason = it }, Modifier.fillMaxWidth(), label = { Text("Reason (optional)") }, singleLine = true)
                    OutlinedTextField(location, { location = it }, Modifier.fillMaxWidth(), label = { Text("Place (optional)") }, singleLine = true)
                    Text(
                        "The signing time is taken from this device. Signing includes all your changes so far.",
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
                                problem = failure.reason.explanation
                            }
                        }
                    },
                    enabled = file != null,
                ) { Text("Continue") }
            } else {
                val details = { SigningDetails(ready, reason.trim(), location.trim()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ store.signInvisibly(details()) }) { Text("Sign invisibly") }
                    Button({ store.chooseLook(details()) }) { Text("Choose a look") }
                }
            }
        },
        dismissButton = { TextButton({ store.show(null) }) { Text("Cancel") } },
    )
}

private fun day(millis: Long) = DAY_PATTERN.format(CalendarDate.ofEpochDay(millis.floorDiv(86_400_000L)))

private val DAY_PATTERN = requireNotNull(DatePattern.of("d mmm yyyy"))

@Composable
private fun SignatureDetailsDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text("Digital signatures") },
    text = {
        Body {
            state.reports.forEachIndexed { index, report ->
                if (index > 0) HorizontalDivider()
                SignatureDetails(store, report)
            }
            Text(
                "This app works offline, so it does not ask the issuer whether a certificate was revoked since. It trusts only the signers you choose.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    },
    confirmButton = { TextButton({ store.show(null) }) { Text("Close") } },
)

@Composable
private fun SignatureDetails(store: SecurityStore, report: SignatureReport) {
    Text(report.signer ?: "Unknown signer", style = MaterialTheme.typography.titleMedium)
    Text(report.explanation)
    val facts = listOfNotNull(
        report.issuer?.let { "Certificate issued by $it" },
        report.signedAt?.let { "Signed $it, by the signer's own clock" },
        report.reason?.let { "Reason: $it" },
        report.location?.let { "Place: $it" },
    )
    for (fact in facts) Text(fact, style = MaterialTheme.typography.bodySmall)
    val certificate = report.certificate ?: return
    if (report.trusted) {
        TextButton({ store.distrust(certificate) }) { Text("Stop trusting this signer") }
    } else if (report.state == SignatureReport.State.Intact) {
        Text(
            "Trust this signer only if you know that the certificate is really theirs. Anyone can make a certificate with any name.",
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton({ store.trust(certificate) }) { Text("Trust this signer") }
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
        title = { Text(if (encrypted) "Change the password" else "Protect with a password") },
        text = {
            Body {
                if (encrypted) {
                    Text("This document has a password. A new one replaces it.")
                    OutlinedButton(store::removeProtection) { Text("Remove the password") }
                } else {
                    Text("The document then opens only with this password. Nobody can recover it, so keep it somewhere safe.")
                }
                PasswordField(open, "Password to open", visible) { open = it }
                if (!visible && open.isNotEmpty()) PasswordField(repeated, "The same password again", visible = false) { repeated = it }
                Tick("Show what I type", visible) { visible = it }
                Advanced(owner.isNotEmpty() || allowed != DocumentPermissions()) {
                    Text(
                        "A second password for full access lets you limit what others may do. Other apps may ignore these limits. " +
                            "Only the password to open really locks the document.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    PasswordField(owner, "Password for full access", visible) { owner = it }
                    Text("Without it, allow", style = MaterialTheme.typography.labelLarge)
                    Tick("Printing", allowed.print) { allowed = allowed.copy(print = it, printHighQuality = it) }
                    Tick("Copying text", allowed.copyText) { allowed = allowed.copy(copyText = it) }
                    Tick("Comments", allowed.annotate) { allowed = allowed.copy(annotate = it) }
                    Tick("Filling in forms", allowed.fillForms) { allowed = allowed.copy(fillForms = it) }
                    Tick("Changing the content", allowed.changeContent) { allowed = allowed.copy(changeContent = it) }
                    Tick("Adding, removing and turning pages", allowed.organizePages) { allowed = allowed.copy(organizePages = it) }
                }
                if (problem != null && problem != ProtectionProblem.NoPassword) Text(problem.explanation, color = MaterialTheme.colorScheme.error)
                if (mistyped && repeated.isNotEmpty()) Text("The two passwords are not the same yet.", color = MaterialTheme.colorScheme.error)
                Banner(
                    "Earlier steps can no longer be undone after this. Your file changes when you save." + state.signatureWarning,
                    Modifier.clip(MaterialTheme.shapes.small),
                    tone = Tone.Warning,
                )
            }
        },
        confirmButton = { Button({ store.protect(settings) }, enabled = problem == null && !mistyped) { Text("Protect") } },
        dismissButton = { TextButton({ store.show(null) }) { Text("Cancel") } },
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
        Text("Advanced", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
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
            "Remove hidden data?",
            "The properties, hidden metadata, attached files and scripts are removed from the document for good. This cannot be undone, " +
                "and earlier steps can no longer be undone either. Comments and form values stay." + state.signatureWarning,
            "Remove",
            store::removeHiddenData,
        )
        return
    }
    AlertDialog(
        onDismissRequest = { store.show(null) },
        title = { Text("Properties and hidden data") },
        text = {
            Body {
                entry("Title", properties.title) { properties = properties.copy(title = it) }
                entry("Author", properties.author) { properties = properties.copy(author = it) }
                entry("Subject", properties.subject) { properties = properties.copy(subject = it) }
                entry("Keywords", properties.keywords) { properties = properties.copy(keywords = it) }
                entry("Made with", properties.creator) { properties = properties.copy(creator = it) }
                entry("PDF written by", properties.producer) { properties = properties.copy(producer = it) }
                for ((name, value) in details.otherProperties) Text("$name: $value", style = MaterialTheme.typography.bodySmall)
                if (details.attachments.isNotEmpty()) {
                    Text("Attached files: ${details.attachments.joinToString()}", style = MaterialTheme.typography.bodySmall)
                }
                if (details.hasScripts) Text("Contains scripts, which this app never runs.", style = MaterialTheme.typography.bodySmall)
                if (state.canChange) TextButton({ confirming = true }) { Text("Remove all hidden data…") }
            }
        },
        confirmButton = {
            Button({ store.setProperties(properties) }, enabled = state.canChange && properties != details.properties) { Text("Change") }
        },
        dismissButton = { TextButton({ store.show(null) }) { Text("Close") } },
    )
}

@Composable
private fun LeftoversDialog(store: SecurityStore, state: SecurityState) = AlertDialog(
    onDismissRequest = { store.show(null) },
    title = { Text("The same words are still elsewhere") },
    text = {
        Body {
            Text("The marked areas are gone, but words from them can still be read in these places:")
            for (leftover in state.leftovers.take(MAX_LEFTOVERS)) {
                val place = when (leftover) {
                    is RedactionLeftover.Page -> "Page ${leftover.index + 1}"
                    is RedactionLeftover.Bookmark -> "Table of contents"
                    is RedactionLeftover.Property -> "Property “${leftover.name}”"
                    is RedactionLeftover.Field -> "Form field “${leftover.name}”"
                }
                Text("$place: ${leftover.text}", style = MaterialTheme.typography.bodyMedium)
            }
            if (state.leftovers.size > MAX_LEFTOVERS) Text("and ${state.leftovers.size - MAX_LEFTOVERS} more")
        }
    },
    confirmButton = { TextButton({ store.show(null) }) { Text("Close") } },
)

private const val MAX_LEFTOVERS = 30
