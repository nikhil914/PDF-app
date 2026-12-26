package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.menu_certificate
import io.github.nikhil914.pdfapp.security.resources.menu_flatten_form
import io.github.nikhil914.pdfapp.security.resources.menu_passwords
import io.github.nikhil914.pdfapp.security.resources.menu_properties
import io.github.nikhil914.pdfapp.security.resources.menu_redact
import io.github.nikhil914.pdfapp.security.resources.menu_reset_form
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What a menu offers for protecting, redacting and forms. [onClose] closes the menu. */
@Composable
fun SecurityEntries(store: SecurityStore, onClose: () -> Unit) {
    val state by store.state.collectAsState()

    @Composable
    fun entry(label: StringResource, icon: ImageVector, enabled: Boolean, action: () -> Unit) = MenuEntry(
        stringResource(label),
        icon,
        {
            onClose()
            action()
        },
        enabled = enabled && state.details != null && !state.working,
    )
    entry(Res.string.menu_redact, AppIcons.Redact, state.canChange, store::startRedacting)
    entry(Res.string.menu_passwords, AppIcons.Lock, state.canProtect) { store.show(SecurityDialog.Protection) }
    entry(Res.string.menu_properties, AppIcons.Info, true) { store.show(SecurityDialog.Properties) }
    if (store.signsWithCertificates) entry(Res.string.menu_certificate, AppIcons.Protect, state.canSign) { store.show(SecurityDialog.Certificate) }
    if (state.form.fillable) {
        HorizontalDivider()
        entry(Res.string.menu_reset_form, AppIcons.Undo, state.canFill) { store.show(SecurityDialog.ResetForm) }
        entry(Res.string.menu_flatten_form, AppIcons.Check, state.canChange) { store.show(SecurityDialog.FlattenForm) }
    }
}
