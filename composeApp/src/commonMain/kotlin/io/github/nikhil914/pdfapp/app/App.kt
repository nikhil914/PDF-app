package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.LibraryData
import io.github.nikhil914.pdfapp.data.RecentFile
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.designsystem.LocalBackStack
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.WidthClass
import io.github.nikhil914.pdfapp.library.LibraryActions
import io.github.nikhil914.pdfapp.library.LibraryScreen
import io.github.nikhil914.pdfapp.organizer.OrganizerScreen
import io.github.nikhil914.pdfapp.reader.ReaderScreen

@Composable
fun App(
    store: AppStore,
    library: Library,
    onOpenUri: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    actions: List<TabAction> = emptyList(),
    /** Shown on the start page in place of recent files, where files cannot be opened again. */
    welcome: String? = null,
    dark: Boolean = isSystemInDarkTheme(),
    /** Tells the system's back button what there is to close. */
    back: BackStack = remember { BackStack() },
) = CompositionLocalProvider(LocalBackStack provides back) {
    val state by store.state.collectAsState()
    val saved by library.data.collectAsState()
    val organizers by store.organizers.state.collectAsState()
    // The document stays open in its tab.
    OnBack(state.active != null) { store.show(null) }
    PdfAppTheme(dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier.fillMaxSize()) {
                BoxWithConstraints {
                    // One document on a phone has its name and a way back in its own bar.
                    val alone = state.active != null && state.tabs.size == 1 && WidthClass.of(maxWidth) == WidthClass.Compact
                    if (state.tabs.isNotEmpty() && !alone) TabStrip(state, store)
                }
                if (state.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
                val active = state.active
                val organizer = organizers[active]
                if (organizer != null) {
                    key(organizer) { OrganizerScreen(organizer.store, organizer.title, { store.organizers.leave(active) }, shrink = organizer.shrink) }
                } else if (active == null) {
                    if (state.ready) Home(store, saved, state.removed, welcome)
                } else {
                    key(active) {
                        val tab by active.state.collectAsState()
                        ReaderScreen(
                            session = tab.session,
                            onOpenUri = { if (isSafeLink(it)) onOpenUri(it) },
                            onCopy = onCopy,
                            slots = editingSlots(active, tab.session, store, actions, onCopy, onOpenUri),
                            onBack = { store.show(null) },
                        )
                    }
                }
            }
        }
        state.password?.let { PasswordDialog(it, store::submitPassword, store::cancelPassword) }
        state.question?.let { QuestionDialog(it) }
        state.error?.let { message ->
            AlertDialog(
                onDismissRequest = store::dismissError,
                text = { Text(message) },
                confirmButton = { TextButton(store::dismissError) { Text("OK") } },
            )
        }
    }
}

@Composable
private fun Home(store: AppStore, saved: LibraryData, removed: RecentFile?, welcome: String?) {
    val previews = store.previews
    LibraryScreen(
        recent = if (welcome == null) saved.recent else null,
        settings = saved.home,
        introduced = saved.introduced || welcome != null,
        removed = removed,
        actions = remember(store) {
            LibraryActions(
                onPick = store::pick,
                onOpen = { store.open(it.location) },
                onTool = store::start,
                onSample = store::openSample,
                onFavourite = { file, favourite -> store.setFavourite(file.location, favourite) },
                onRemove = { store.forget(it.location) },
                onUndoRemoval = store::undoRemoval,
                onRemovalSettled = store::settleRemoval,
                onSettings = store::setHome,
                onIntroduced = store::finishIntroduction,
            )
        },
        preview = { previews?.find(it.location) },
        previewVersion = previews?.version?.collectAsState()?.value ?: 0,
        welcome = welcome,
    )
}

/** A document must not be able to start other programs or open local files. */
internal fun isSafeLink(uri: String): Boolean =
    uri.substringBefore(':', "").lowercase() in setOf("http", "https", "mailto")

@Composable
private fun TabStrip(state: AppState, store: AppStore) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ store.show(null) }) {
                Icon(
                    AppIcons.Home,
                    "Start page",
                    tint = if (state.active == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                for (tab in state.tabs) {
                    val selected = tab == state.active
                    val shown by tab.state.collectAsState()
                    val editor by tab.editor.state.collectAsState()
                    Row(
                        Modifier
                            .background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { store.show(tab) }
                            .padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (editor.isModified) "• ${shown.name}" else shown.name,
                            Modifier.widthIn(max = 200.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        IconButton({ store.close(tab) }) { Icon(AppIcons.Close, "Close ${shown.name}", Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordDialog(request: PasswordRequest, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember(request.location) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password needed") },
        text = {
            Box {
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text(request.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingText = { if (request.wrong) Text("That password did not work.") },
                    isError = request.wrong,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onSubmit(password) }),
                    modifier = Modifier.focusRequester(focus),
                )
            }
        },
        confirmButton = { TextButton({ onSubmit(password) }) { Text("Open") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}
