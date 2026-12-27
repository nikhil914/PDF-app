package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.leave_side_by_side
import io.github.nikhil914.pdfapp.app.resources.open_file_beside
import io.github.nikhil914.pdfapp.app.resources.same_document_again
import io.github.nikhil914.pdfapp.app.resources.side_by_side
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.readaloud.rememberSpeechFollower
import io.github.nikhil914.pdfapp.reader.ReaderPair
import io.github.nikhil914.pdfapp.reader.ReaderPane
import io.github.nikhil914.pdfapp.reader.ReaderScreen
import org.jetbrains.compose.resources.stringResource

/** The document in use, alone or next to another one. */
@Composable
internal fun OpenDocument(
    active: DocumentTab,
    pair: SideBySide?,
    store: AppStore,
    actions: List<TabAction>,
    onOpenUri: (String) -> Unit,
    onCopy: (String) -> Unit,
) {
    val sides = pair?.sides ?: listOf(Side(active))
    val inUse = pair?.inUse ?: sides.single()
    val follow = { uri: String -> if (isSafeLink(uri)) onOpenUri(uri) }
    // Before what the reader itself closes, whichever side is in use.
    EditingBack(inUse.tab, store.toolbox)
    val panes = sides.map { side ->
        key(side) {
            val tab by side.tab.state.collectAsState()
            val editor by side.tab.editor.state.collectAsState()
            val session = tab.sessionAt(side.again)
            // On both sides, so that the page that is read stays in view while the other one is in use.
            val follower = store.narrator?.let { rememberSpeechFollower(it, side.tab.spoken, session, leads = side == inUse || side.tab !== inUse.tab) }
            val slots = editingSlots(side.tab, session, store, actions, onCopy, onOpenUri, follower, inUse = side == inUse)
            ReaderPane(side, if (editor.isModified) "• ${tab.name}" else tab.name, session, slots)
        }
    }
    val sideBySide = store.sideBySide
    ReaderScreen(
        pane = panes[sides.indexOf(inUse)],
        onOpenUri = follow,
        onCopy = onCopy,
        pair = pair?.let {
            ReaderPair(
                first = panes[0],
                second = panes[1],
                secondInUse = it.secondInUse,
                share = it.share,
                linked = it.linked,
                onUse = sideBySide::use,
                onShare = sideBySide::setShare,
                onLink = sideBySide::link,
                onSwap = sideBySide::swap,
                onClose = sideBySide::close,
                choices = { second, close -> SideChoices(it.side(!second).tab, store, close) { tab -> if (tab == null) sideBySide.openFile(second) else sideBySide.show(tab, second) } },
            )
        },
        onBack = { if (pair == null) store.show(null) else sideBySide.close() },
    )
}

/**
 * What can be shown next to [beside], for a menu.
 *
 * @param onChoose gets null when a file is to be opened first
 */
@Composable
internal fun SideChoices(beside: DocumentTab, store: AppStore, onClose: () -> Unit, onChoose: (DocumentTab?) -> Unit) {
    val state by store.state.collectAsState()

    @Composable
    fun entry(text: String, tab: DocumentTab?) = MenuEntry(
        text,
        if (tab == null) AppIcons.OpenFile else if (tab === beside) AppIcons.Duplicate else AppIcons.Document,
        {
            onChoose(tab)
            onClose()
        },
    )
    for (tab in state.tabs) if (tab !== beside) entry(tab.name, tab)
    entry(stringResource(Res.string.same_document_again), beside)
    entry(stringResource(Res.string.open_file_beside), null)
}

/** Starts the side by side view with the document in use, or leaves it. */
@Composable
internal fun SideBySideButton(active: DocumentTab, pair: SideBySide?, store: AppStore) {
    var choosing by remember { mutableStateOf(false) }
    Box {
        if (pair != null) {
            IconAction(AppIcons.SideBySide, stringResource(Res.string.leave_side_by_side), { store.sideBySide.close() }, tint = MaterialTheme.colorScheme.primary)
        } else {
            IconAction(AppIcons.SideBySide, stringResource(Res.string.side_by_side), { choosing = true })
        }
        DropdownMenu(choosing, { choosing = false }) {
            SideChoices(active, store, { choosing = false }, store.sideBySide::start)
        }
    }
}
