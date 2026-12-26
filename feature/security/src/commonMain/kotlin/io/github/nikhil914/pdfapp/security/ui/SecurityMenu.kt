package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityStore

/** The toolbar button for signing, protecting and redacting. */
@Composable
fun SecurityMenu(store: SecurityStore) {
    val state by store.state.collectAsState()
    var open by remember { mutableStateOf(false) }

    @Composable
    fun entry(label: String, enabled: Boolean, action: () -> Unit) = DropdownMenuItem(
        text = { Text(label) },
        enabled = enabled && !state.working,
        onClick = {
            open = false
            action()
        },
    )

    Box {
        IconButton({ open = true }, enabled = state.details != null) { Icon(Icons.Default.Lock, "Sign and protect") }
        DropdownMenu(open, { open = false }) {
            entry("Add signature…", state.canChange) { store.show(SecurityDialog.Signatures) }
            if (store.signsWithCertificates) entry("Sign with certificate…", state.canSign) { store.show(SecurityDialog.Certificate) }
            HorizontalDivider()
            entry("Redact…", state.canChange, store::startRedacting)
            entry("Passwords and permissions…", state.canProtect) { store.show(SecurityDialog.Protection) }
            entry("Properties and hidden data…", true) { store.show(SecurityDialog.Properties) }
            if (state.form.fillable) {
                HorizontalDivider()
                entry("Reset form…", state.canFill) { store.show(SecurityDialog.ResetForm) }
                entry("Flatten form…", state.canChange) { store.show(SecurityDialog.FlattenForm) }
            }
        }
    }
}
