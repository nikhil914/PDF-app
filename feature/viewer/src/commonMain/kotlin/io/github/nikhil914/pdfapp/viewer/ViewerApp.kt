package io.github.nikhil914.pdfapp.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.reader.ReaderScreen

@Composable
fun ViewerApp(
    store: ViewerStore,
    welcome: String,
    onPick: () -> Unit,
    onOpenUri: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by store.state.collectAsState()
    PdfAppTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier.fillMaxSize()) {
                val document = state.document
                if (document != null) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            document.name,
                            Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        TextButton(onPick) { Text("Open another PDF") }
                    }
                }
                if (state.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (document != null) {
                    key(document) { ReaderScreen(document.session, { if (isSafeLink(it)) onOpenUri(it) }, onCopy) }
                } else {
                    Welcome(welcome, onPick)
                }
            }
        }
        state.password?.let { PasswordDialog(it, store::submitPassword, store::cancelPassword) }
        state.error?.let { message ->
            AlertDialog(
                onDismissRequest = store::dismissError,
                text = { Text(message) },
                confirmButton = { TextButton(store::dismissError) { Text("OK") } },
            )
        }
    }
}

/** A document must not be able to run scripts or open local files. */
private fun isSafeLink(uri: String) = uri.substringBefore(':', "").lowercase() in setOf("http", "https", "mailto")

@Composable
private fun Welcome(text: String, onPick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Read a PDF", style = MaterialTheme.typography.headlineMedium)
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onPick) { Text("Choose a PDF") }
    }
}

@Composable
private fun PasswordDialog(request: PasswordRequest, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember(request.file) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password needed") },
        text = {
            OutlinedTextField(
                password,
                { password = it },
                label = { Text(request.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingText = { if (request.wrong) Text("That password did not work.") },
                isError = request.wrong,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSubmit(password) }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton({ onSubmit(password) }) { Text("Open") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}
