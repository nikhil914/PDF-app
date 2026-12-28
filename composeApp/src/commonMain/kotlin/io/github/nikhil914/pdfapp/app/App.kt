package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.LibraryData
import io.github.nikhil914.pdfapp.data.RecentFile
import io.github.nikhil914.pdfapp.data.ThemeChoice
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Artwork
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.designsystem.DialogIllustration
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.LocalBackStack
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.designsystem.WidthClass
import io.github.nikhil914.pdfapp.designsystem.isPhone
import io.github.nikhil914.pdfapp.library.LibraryActions
import io.github.nikhil914.pdfapp.library.LibraryScreen
import io.github.nikhil914.pdfapp.library.SettingsActions
import io.github.nikhil914.pdfapp.library.SettingsScreen
import io.github.nikhil914.pdfapp.organizer.OrganizerScreen
import io.github.nikhil914.pdfapp.reader.ReaderScreen
import io.github.nikhil914.pdfapp.scan.ScanScreen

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
    /** Whether the device asks for dark colours. The user can choose otherwise. */
    dark: Boolean = isSystemInDarkTheme(),
    /** Tells the system's back button what there is to close. */
    back: BackStack = remember { BackStack() },
    /** Told which colours the app uses, for what the system draws around it. */
    onDark: (Boolean) -> Unit = {},
) = CompositionLocalProvider(LocalBackStack provides back) {
    val state by store.state.collectAsState()
    val saved by library.data.collectAsState()
    val organizers by store.organizers.state.collectAsState()
    val scan by store.scans.state.collectAsState()
    // The document stays open in its tab.
    OnBack(state.active != null) { store.show(null) }
    val pair = state.pair
    OnBack(pair != null) { store.sideBySide.close() }
    val isDark = when (saved.appearance.theme) {
        ThemeChoice.System -> dark
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
    }
    LaunchedEffect(isDark) { onDark(isDark) }
    PdfAppTheme(isDark, saved.appearance.reduceMotion) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier.fillMaxSize()) {
                BoxWithConstraints {
                    // One document on a phone has its name and a way back in its own bar. Two need the room.
                    val hidden = if (pair != null) {
                        WidthClass.of(maxWidth) == WidthClass.Compact || maxHeight < LOW
                    } else {
                        state.active != null && state.tabs.size == 1 && isPhone(maxWidth)
                    }
                    if (state.tabs.isNotEmpty() && !hidden) TabStrip(state, store, startsPair = state.active != null && organizers[state.active] == null)
                }
                if (state.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
                val active = state.active
                val organizer = organizers[active]
                Box(Modifier.weight(1f)) {
                    if (organizer != null) {
                        key(organizer) { OrganizerScreen(organizer.store, organizer.title, { store.organizers.leave(active) }, shrink = organizer.shrink) }
                    } else if (active == null && scan.open && !state.settings) {
                        ScanScreen(store.scans)
                    } else if (active == null) {
                        if (state.settings) {
                            Settings(store, saved) { store.show(null) }
                        } else if (state.ready) {
                            Home(store, saved, state.removed, welcome)
                        }
                    } else {
                        // Going to two documents and back keeps the pages that are on screen.
                        key(pair?.origin ?: active) { OpenDocument(active, pair, store, actions, onOpenUri, onCopy) }
                    }
                }
                val narrator = store.narrator
                if (narrator != null && (active == null || organizer != null) && narrator.isReading()) PlayerElsewhere(narrator, store)
            }
        }
        state.password?.let { PasswordDialog(it, store::submitPassword, store::cancelPassword) }
        state.question?.let { QuestionDialog(it) }
        state.problem?.let { ProblemDialog(it, store::dismissError) }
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
                onOpenSettings = store::showSettings,
            )
        },
        preview = { previews?.find(it.location) },
        previewVersion = previews?.version?.collectAsState()?.value ?: 0,
        welcome = welcome,
    )
}

@Composable
private fun Settings(store: AppStore, saved: LibraryData, onClose: () -> Unit) {
    val tools by store.toolbox.settings.collectAsState()
    val previews = store.previews
    val version = previews?.version?.collectAsState()?.value ?: 0
    val pictures by produceState<Long?>(null, version) { value = previews?.size() }
    SettingsScreen(
        appearance = saved.appearance,
        readingMode = saved.settings.readingMode,
        author = tools.author,
        penOnly = tools.penOnly,
        pictures = pictures?.let { if (it == 0L) "" else readableSize(it) },
        actions = remember(store) {
            SettingsActions(
                onAppearance = store::setAppearance,
                onReadingMode = store::setReadingMode,
                onAuthor = { name -> store.changeTools { it.copy(author = name) } },
                onPenOnly = { only -> store.changeTools { it.copy(penOnly = only) } },
                onClearPictures = store::clearPreviews,
            )
        },
        onClose = onClose,
    )
}

private fun readableSize(bytes: Long): String =
    if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB" else "${bytes / 1_000_000}.${bytes % 1_000_000 / 100_000} MB"

/** A document must not be able to start other programs or open local files. */
internal fun isSafeLink(uri: String): Boolean =
    uri.substringBefore(':', "").lowercase() in setOf("http", "https", "mailto")

@Composable
private fun TabStrip(state: AppState, store: AppStore, startsPair: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconAction(
                AppIcons.Home,
                "Start page",
                { store.show(null) },
                tint = if (state.active == null) colors.primary else colors.onSurfaceVariant,
            )
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                for (tab in state.tabs) key(tab) { Tab(tab, selected = tab == state.active, state.sideBySide?.contains(tab) == true, store) }
            }
            val active = state.active
            if (startsPair && active != null) SideBySideButton(active, state.pair, store)
        }
    }
}

@Composable
private fun Tab(tab: DocumentTab, selected: Boolean, paired: Boolean, store: AppStore) {
    val colors = MaterialTheme.colorScheme
    val shown by tab.state.collectAsState()
    val editor by tab.editor.state.collectAsState()
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) bringIntoView.bringIntoView() }
    Row(
        Modifier
            .bringIntoViewRequester(bringIntoView)
            .heightIn(min = TouchTarget)
            .background(if (selected) colors.surface else colors.surfaceContainer)
            .drawBehind {
                if (selected) drawRect(colors.primary, Offset(0f, size.height - MARK.toPx()), Size(size.width, MARK.toPx()))
            }
            .selectable(selected, role = Role.Tab) { store.show(tab) }
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (paired) Icon(AppIcons.SideBySide, null, Modifier.padding(end = 6.dp).size(16.dp), tint = colors.onSurfaceVariant)
        Text(
            if (editor.isModified) "• ${shown.name}" else shown.name,
            Modifier.widthIn(max = 200.dp),
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
        )
        IconButton({ store.close(tab) }, Modifier.size(TouchTarget)) {
            Icon(AppIcons.Close, "Close ${shown.name}", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
    }
}

/** A window this low, such as a phone on its side, has no room for the tabs above two documents. */
private val LOW = 480.dp

/** How thick the line below the active tab is. */
private val MARK = 3.dp

/** Says what happened, and offers the one step that helps. */
@Composable
private fun ProblemDialog(problem: Problem, onDismiss: () -> Unit) {
    val title = problem.title
    val action = problem.action
    val close = @Composable { TextButton(onDismiss) { Text(if (action == null) "OK" else "Close") } }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = when {
            problem.damaged -> ({ DialogIllustration(Artwork.Damaged) })
            title != null -> ({ Icon(AppIcons.Warning, null, tint = MaterialTheme.colorScheme.error) })
            else -> null
        },
        title = title?.let { { Text(it) } },
        text = { Text(problem.text) },
        confirmButton = {
            if (action == null) {
                close()
            } else {
                Button({
                    onDismiss()
                    problem.onAction()
                }) { Text(action) }
            }
        },
        dismissButton = if (action == null) null else close,
    )
}

@Composable
private fun PasswordDialog(request: PasswordRequest, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember(request.location) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { DialogIllustration(Artwork.Locked) },
        title = { Text("Password needed") },
        text = {
            Box {
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text(request.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingText = { if (request.wrong) Text("That password did not work. Check capital letters and try again.") },
                    isError = request.wrong,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onSubmit(password) }),
                    modifier = Modifier.focusRequester(focus),
                )
            }
        },
        confirmButton = { Button({ onSubmit(password) }, enabled = password.isNotEmpty()) { Text("Open") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}
