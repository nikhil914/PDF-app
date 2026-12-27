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

/** Going back gives up placing a signature or marking areas, asking first when marks would be lost. */
@Composable
fun SecurityBack(store: SecurityStore, enabled: Boolean = true) {
    val state by store.state.collectAsState()
    var leaving by remember(store) { mutableStateOf(false) }
    OnBack(enabled && (state.placing != null || state.redacting)) {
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
        title = { Text("Stop redacting?") },
        text = { Text("Nothing has been removed yet. The areas you marked are forgotten.") },
        confirmButton = {
            TextButton({
                leaving = false
                store.stopRedacting()
            }) { Text("Stop") }
        },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep marking") } },
    )
}
