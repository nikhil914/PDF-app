package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.redact_keep
import io.github.nikhil914.pdfapp.security.resources.redact_stop
import io.github.nikhil914.pdfapp.security.resources.redact_stop_text
import io.github.nikhil914.pdfapp.security.resources.redact_stop_title
import org.jetbrains.compose.resources.stringResource

/** Going back gives up placing a signature or marking areas, asking first when marks would be lost. */
@Composable
fun SecurityBack(store: SecurityStore) {
    val state by store.state.collectAsState()
    var leaving by remember(store) { mutableStateOf(false) }
    OnBack(state.placing != null || state.redacting) {
        when {
            // A signature or redaction is being written; it finishes by itself.
            state.working -> Unit
            state.placing != null -> store.cancelPlacing()
            state.areas.isEmpty() -> store.stopRedacting()
            else -> leaving = true
        }
    }
    if (!leaving) return
    AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(Res.string.redact_stop_title)) },
        text = { Text(stringResource(Res.string.redact_stop_text)) },
        confirmButton = {
            TextButton({
                leaving = false
                store.stopRedacting()
            }) { Text(stringResource(Res.string.redact_stop)) }
        },
        dismissButton = { TextButton({ leaving = false }) { Text(stringResource(Res.string.redact_keep)) } },
    )
}
