package io.github.nikhil914.pdfapp.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import io.github.nikhil914.pdfapp.app.App
import io.github.nikhil914.pdfapp.app.AppStore
import io.github.nikhil914.pdfapp.app.SpeechTools
import io.github.nikhil914.pdfapp.app.Toolbox
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.engine.kite.BuiltInOutliner
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val library = Library(BrowserText("library"))
    val files = BrowserFiles()
    val drafts = Drafts(BrowserDrafts)
    val store = AppStore(
        engine = KiteEngine(),
        annotator = KiteAnnotator(BuiltInOutliner()),
        editor = KitePageEditor(),
        security = SecurityTools(KiteSecurity(), identities = null, SignatureBook(BrowserText("signatures"))),
        // A page has no safe place for a key.
        ai = null,
        library = library,
        files = files,
        drafts = drafts,
        // Browsers do not tell pages who is using them.
        toolbox = Toolbox(BrowserText("tools"), author = "", now = ::now, formatDate = ::formatDateTime),
        scope = scope,
        cacheBytes = MEMORY,
        historyBytes = MEMORY,
        now = ::now,
        today = ::today,
        speech = SpeechTools(BrowserSpeech(), BrowserText("speech")),
    )
    acceptDroppedPdfs { store.open(files.add(it)) }
    handleShortcuts(
        mapOf(
            "o" to { _ -> store.pick() },
            "s" to { shift -> store.state.value.active?.let(if (shift) store::saveAs else store::save) },
        ),
    )
    warnBeforeLeaving { store.scans.state.value.pages.isNotEmpty() || store.state.value.tabs.any { it.editor.state.value.isModified } }
    onHidden(store::keepDrafts)
    scope.launch { store.title().collect { document.title = it } }
    scope.launch {
        // Two windows must not bring back the same changes.
        if (claimFirstWindow().await<JsBoolean>().toBoolean()) {
            try {
                files.tidy(drafts.locations().toSet())
                store.recover()
            } catch (_: IllegalStateException) {
                // Without storage there is nothing to bring back.
            }
        }
        store.openLocations().collect { open ->
            try {
                files.keepOnly(open)
            } catch (failure: Exception) {
                store.fail("Unsaved changes cannot be brought back if this page closes, so save often. ${failure.message}")
            }
        }
    }
    ComposeViewport { App(store, library, ::openLink, ::copy, welcome = WELCOME) }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun AppStore.title(): Flow<String> = state.flatMapLatest { it.active?.state ?: flowOf(null) }
    .map { tab -> if (tab == null) "PDF App" else "${tab.name} - PDF App" }
    .distinctUntilChanged()

@OptIn(ExperimentalCoroutinesApi::class)
private fun AppStore.openLocations(): Flow<Set<String>> = state.flatMapLatest { app ->
    if (app.tabs.isEmpty()) flowOf(emptySet()) else combine(app.tabs.map { it.state }) { tabs -> tabs.map { it.location }.toSet() }
}.distinctUntilChanged()

private const val MEMORY = 128L shl 20
private const val WELCOME = "Choose a file or drop it here. It stays in this browser and is not uploaded."
