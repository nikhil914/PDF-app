package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.colors
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.security.Placing
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.headline
import kotlinx.coroutines.launch

/**
 * Notices and tools shown between the toolbar and the pages.
 *
 * @param found places of the current search results, for marking them all at once
 * @param foundEverywhere false when the search stopped before the last page
 * @param selection works out the places of the selected text, null when it cannot; null when none is selected
 */
@Composable
fun SecurityStrip(
    store: SecurityStore,
    found: List<RedactionArea>,
    foundEverywhere: Boolean,
    selection: (suspend () -> List<RedactionArea>?)?,
    modifier: Modifier = Modifier,
) {
    val state by store.state.collectAsState()
    var formNoteClosed by remember(store) { mutableStateOf(false) }
    val placing = state.placing
    Column(modifier.fillMaxWidth()) {
        if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.verdict?.let { verdict ->
            Strip {
                Icon(verdict.icon, null, Modifier.size(20.dp), tint = verdict.tint)
                Text(verdict.headline(state.reports.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton({ store.show(SecurityDialog.SignatureDetails) }) { Text("Details") }
            }
        }
        if (state.form.calculated && state.form.fillable && !formNoteClosed) {
            Strip {
                Icon(Icons.Default.Info, null, Modifier.size(20.dp))
                Text(
                    "This form works out some values with scripts, which this app does not run. Check totals yourself.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton({ formNoteClosed = true }) { Text("OK") }
            }
        }
        when {
            placing != null -> PlacingTools(store, placing, state.working)
            state.redacting -> RedactionTools(store, state.areas, found, foundEverywhere, selection, state.working)
        }
    }
}

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun PlacingTools(store: SecurityStore, placing: Placing, working: Boolean) = Strip {
    Text(
        if (placing.placement == null) "Click where the signature should go." else "Drag to move it, or pull the corner to change its size.",
        Modifier.weight(1f),
        style = MaterialTheme.typography.bodyMedium,
    )
    TextButton(store::cancelPlacing, enabled = !working) { Text("Cancel") }
    Button(store::finishPlacing, enabled = placing.placement != null && !working) {
        Text(if (placing.signing == null) "Place" else "Sign")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RedactionTools(
    store: SecurityStore,
    areas: List<RedactionArea>,
    found: List<RedactionArea>,
    foundEverywhere: Boolean,
    selection: (suspend () -> List<RedactionArea>?)?,
    working: Boolean,
) {
    val scope = rememberCoroutineScope()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier.fillMaxWidth().padding(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Redact, null, Modifier.size(24.dp), tint = ToolFamily.Protect.colors.content)
                Column {
                    Text(
                        if (areas.size == 1) "1 area marked" else if (areas.isNotEmpty()) "${areas.size} areas marked" else "Drag over what should be removed",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text("Nothing is removed until you confirm. After that it is gone for good.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (selection != null) {
                TextButton({
                    scope.launch {
                        val areas = selection()
                        if (areas == null) store.tell("Part of the selected text cannot be read, so nothing was marked.") else store.mark(areas)
                    }
                }) { Text("Mark selected text") }
            }
            if (found.isNotEmpty()) {
                TextButton({
                    store.mark(found)
                    if (!foundEverywhere) store.tell("There are too many results to list, so only the first ones are marked. Search again after redacting.")
                }) { Text("Mark all search results") }
            }
            if (areas.isNotEmpty()) TextButton(store::clearMarks) { Text("Clear marks") }
            TextButton(store::stopRedacting, enabled = !working) { Text("Cancel") }
            Button({ store.show(SecurityDialog.Redact) }, enabled = areas.isNotEmpty() && !working) { Text("Redact…") }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private val SignatureVerdict.icon
    get() = when (this) {
        SignatureVerdict.Trusted -> Icons.Default.CheckCircle
        SignatureVerdict.UnknownSigner -> Icons.Default.Info
        SignatureVerdict.Uncertain, SignatureVerdict.Invalid -> Icons.Default.Warning
    }

private val SignatureVerdict.tint: Color
    @Composable get() = when (this) {
        SignatureVerdict.Trusted -> Color(0xFF3C8D40)
        SignatureVerdict.UnknownSigner -> MaterialTheme.colorScheme.onSurfaceVariant
        SignatureVerdict.Uncertain -> Color(0xFFC77700)
        SignatureVerdict.Invalid -> MaterialTheme.colorScheme.error
    }
