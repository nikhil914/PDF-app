package io.github.nikhil914.pdfapp.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppSnackbarHost
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.scan.resources.Res
import io.github.nikhil914.pdfapp.scan.resources.add_camera
import io.github.nikhil914.pdfapp.scan.resources.add_photos
import io.github.nikhil914.pdfapp.scan.resources.adding
import io.github.nikhil914.pdfapp.scan.resources.choose_photos
import io.github.nikhil914.pdfapp.scan.resources.close_scan
import io.github.nikhil914.pdfapp.scan.resources.discard
import io.github.nikhil914.pdfapp.scan.resources.discard_many
import io.github.nikhil914.pdfapp.scan.resources.discard_one
import io.github.nikhil914.pdfapp.scan.resources.discard_title
import io.github.nikhil914.pdfapp.scan.resources.empty_text
import io.github.nikhil914.pdfapp.scan.resources.empty_title
import io.github.nikhil914.pdfapp.scan.resources.keep
import io.github.nikhil914.pdfapp.scan.resources.making
import io.github.nikhil914.pdfapp.scan.resources.ok
import io.github.nikhil914.pdfapp.scan.resources.one_page
import io.github.nikhil914.pdfapp.scan.resources.page_count
import io.github.nikhil914.pdfapp.scan.resources.page_deleted
import io.github.nikhil914.pdfapp.scan.resources.problem_document
import io.github.nikhil914.pdfapp.scan.resources.problem_no_picture
import io.github.nikhil914.pdfapp.scan.resources.problem_some_left_out
import io.github.nikhil914.pdfapp.scan.resources.problem_storage
import io.github.nikhil914.pdfapp.scan.resources.save_pdf
import io.github.nikhil914.pdfapp.scan.resources.saving
import io.github.nikhil914.pdfapp.scan.resources.scan
import io.github.nikhil914.pdfapp.scan.resources.undo
import io.github.nikhil914.pdfapp.scan.resources.use_camera
import org.jetbrains.compose.resources.stringResource

/** The pages of a scan, on the way from paper to a PDF. */
@Composable
fun ScanScreen(store: ScanStore, modifier: Modifier = Modifier) {
    val state by store.state.collectAsState()
    var discarding by remember { mutableStateOf(false) }
    val leave = { if (state.pages.isEmpty()) store.discard() else discarding = true }
    val shown = state.pages.indexOfFirst { it.id == state.shown }

    OnBack {
        when {
            // Whatever is being written finishes by itself.
            state.work != null -> Unit
            shown >= 0 -> store.show(null)
            else -> leave()
        }
    }

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            if (shown >= 0) {
                key(state.shown) { PageEditor(store, state, shown) }
            } else {
                Pages(store, state, leave)
            }
            val snackbars = remember { SnackbarHostState() }
            RemovalNotice(store, state.removed, snackbars)
            AppSnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp).widthIn(max = 560.dp))
            state.work?.let { Working(it) }
        }
    }

    val problem = state.problem?.let { stringResource(it.text) } ?: state.cameraProblem
    if (problem != null) {
        AlertDialog(
            onDismissRequest = store::dismissProblem,
            text = { Text(problem) },
            confirmButton = { TextButton(store::dismissProblem) { Text(stringResource(Res.string.ok)) } },
        )
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(Res.string.discard_title)) },
            text = {
                Text(if (state.pages.size == 1) stringResource(Res.string.discard_one) else stringResource(Res.string.discard_many, state.pages.size))
            },
            confirmButton = {
                TextButton({
                    discarding = false
                    store.discard()
                }) { Text(stringResource(Res.string.discard)) }
            },
            dismissButton = { TextButton({ discarding = false }) { Text(stringResource(Res.string.keep)) } },
        )
    }
}

private val ScanProblem.text
    get() = when (this) {
        ScanProblem.NoPicture -> Res.string.problem_no_picture
        ScanProblem.SomeLeftOut -> Res.string.problem_some_left_out
        ScanProblem.Storage -> Res.string.problem_storage
        ScanProblem.Document -> Res.string.problem_document
    }

@Composable
private fun Pages(store: ScanStore, state: ScanState, onLeave: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(Space.XSmall, Space.XSmall, Space.Large, Space.XSmall),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(AppIcons.Close, stringResource(Res.string.close_scan), onLeave)
            Column(Modifier.weight(1f).padding(horizontal = Space.Small)) {
                Text(stringResource(Res.string.scan), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (state.pages.isNotEmpty()) {
                    Text(
                        if (state.pages.size == 1) stringResource(Res.string.one_page) else stringResource(Res.string.page_count, state.pages.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.pages.isNotEmpty()) Button(store::save) { Text(stringResource(Res.string.save_pdf)) }
        }
        if (state.pages.isEmpty()) NoPages(store) else ScannedPages(store, state)
    }
}

@Composable
private fun ColumnScope.NoPages(store: ScanStore) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        EmptyState(AppIcons.Scan, stringResource(Res.string.empty_title), stringResource(Res.string.empty_text), family = ToolFamily.Organize) {
            if (store.hasCamera) {
                Button(store::addFromCamera) { Text(stringResource(Res.string.use_camera)) }
                OutlinedButton(store::addPhotos) { Text(stringResource(Res.string.choose_photos)) }
            } else {
                Button(store::addPhotos) { Text(stringResource(Res.string.choose_photos)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ScannedPages(store: ScanStore, state: ScanState) {
    ScanGrid(store, state.pages, Modifier.weight(1f).fillMaxWidth())
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier.fillMaxWidth().padding(Space.Large, Space.Small),
            horizontalArrangement = Arrangement.spacedBy(Space.Medium, Alignment.CenterHorizontally),
        ) {
            if (store.hasCamera) AddButton(AppIcons.Scan, stringResource(Res.string.add_camera), store::addFromCamera)
            AddButton(AppIcons.Pictures, stringResource(Res.string.add_photos), store::addPhotos)
        }
    }
}

@Composable
private fun AddButton(icon: ImageVector, label: String, onClick: () -> Unit) = OutlinedButton(onClick) {
    Icon(icon, null, Modifier.padding(end = Space.Small).size(20.dp))
    Text(label)
}

@Composable
private fun RemovalNotice(store: ScanStore, removed: RemovedPage?, snackbars: SnackbarHostState) {
    val message = removed?.let { stringResource(Res.string.page_deleted, it.position + 1) }
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(removed) {
        if (message == null) return@LaunchedEffect
        when (snackbars.showSnackbar(message, undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> store.undoRemoval()
            SnackbarResult.Dismissed -> store.settleRemoval()
        }
    }
    DisposableEffect(store) { onDispose { store.settleRemoval() } }
}

/** Covers the screen, so nothing can be changed halfway through. */
@Composable
private fun Working(work: ScanWork) {
    val label = when (work) {
        ScanWork.Adding -> stringResource(Res.string.adding)
        is ScanWork.Making -> stringResource(Res.string.making, work.page, work.pages)
        ScanWork.Saving -> stringResource(Res.string.saving)
    }
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxSize().clickable(interaction, indication = null) {}) {
        if (work is ScanWork.Making) {
            LinearProgressIndicator({ (work.page - 1f) / work.pages }, Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Text(
            label,
            Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(Space.Large, 6.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
