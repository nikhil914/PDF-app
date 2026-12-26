package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.Motion
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.Signed
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.sign_cancel
import io.github.nikhil914.pdfapp.security.resources.sign_done_certificate
import io.github.nikhil914.pdfapp.security.resources.sign_done_picture
import io.github.nikhil914.pdfapp.security.resources.sign_place
import io.github.nikhil914.pdfapp.security.resources.sign_place_hint
import io.github.nikhil914.pdfapp.security.resources.sign_place_start
import io.github.nikhil914.pdfapp.security.resources.sign_place_title
import io.github.nikhil914.pdfapp.security.resources.sign_save
import io.github.nikhil914.pdfapp.security.resources.sign_title
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** The bar at the top of a phone while a signature waits for its place. */
@Composable
fun RowScope.PlacingBar() = Text(
    stringResource(Res.string.sign_place_title),
    Modifier.weight(1f).padding(horizontal = Space.Medium).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
)

/** What to do with a signature that waits for its place, and the button that puts it there. */
@Composable
fun PlacingTray(store: SecurityStore, compact: Boolean) {
    val state by store.state.collectAsState()
    val placing = state.placing ?: return
    val hint = stringResource(if (placing.placement == null) Res.string.sign_place_start else Res.string.sign_place_hint)
    val finish = stringResource(if (placing.signing == null) Res.string.sign_place else Res.string.sign_title)
    val ready = placing.placement != null && !state.working
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        if (compact) {
            Column(Modifier.fillMaxWidth().padding(Space.Large, Space.Medium), verticalArrangement = Arrangement.spacedBy(Space.Medium)) {
                Text(hint, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.Medium)) {
                    OutlinedButton(store::cancelPlacing, Modifier.weight(1f), enabled = !state.working) { Text(stringResource(Res.string.sign_cancel)) }
                    Button(store::finishPlacing, Modifier.weight(1f), enabled = ready) { Text(finish) }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(Space.Large, Space.XSmall),
                horizontalArrangement = Arrangement.spacedBy(Space.Medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(hint, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(store::cancelPlacing, enabled = !state.working) { Text(stringResource(Res.string.sign_cancel)) }
                Button(store::finishPlacing, enabled = ready) { Text(finish) }
            }
        }
    }
}

/** Says for a moment that the signature is in the document, and offers to save it. */
@Composable
fun SignedNote(store: SecurityStore, onSave: () -> Unit, modifier: Modifier = Modifier) {
    val state by store.state.collectAsState()
    val signed = state.signed
    // Still there while it fades.
    var last by remember { mutableStateOf(Signed.Picture) }
    if (signed != null) last = signed
    LaunchedEffect(signed) {
        if (signed == null) return@LaunchedEffect
        delay(SHOWN_FOR)
        store.dismissSigned()
    }
    AnimatedVisibility(
        signed != null,
        modifier,
        enter = fadeIn(Motion.standard()) + scaleIn(Motion.standard(), initialScale = 0.9f),
        exit = fadeOut(Motion.standard()),
    ) {
        Surface(Modifier.padding(Space.Large).widthIn(max = 480.dp), shape = MaterialTheme.shapes.medium, shadowElevation = 4.dp) {
            Banner(
                stringResource(if (last == Signed.Picture) Res.string.sign_done_picture else Res.string.sign_done_certificate),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                Tone.Success,
            ) {
                TextButton({
                    store.dismissSigned()
                    onSave()
                }) { Text(stringResource(Res.string.sign_save)) }
            }
        }
    }
}

private const val SHOWN_FOR = 6_000L
