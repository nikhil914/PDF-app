package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.ReaderSettings
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PdfFile(val name: String, val bytes: ByteArray)

/** Reads the file at a path on desktop or a content URI on Android. */
fun interface FileReader {
    suspend fun read(location: String): PdfFile
}

class FileReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

class DocumentTab(val location: String, val name: String, val session: ReaderSession)

data class PasswordRequest(val location: String, val name: String, val wrong: Boolean)

data class AppState(
    val tabs: List<DocumentTab> = emptyList(),
    /** The open tab, or null while the library is shown. */
    val active: DocumentTab? = null,
    val opening: Boolean = false,
    val password: PasswordRequest? = null,
    val error: String? = null,
)

/** Open documents and what connects them to the library. [scope] must run on the UI thread. */
class AppStore(
    private val engine: PdfEngine,
    private val library: Library,
    private val files: FileReader,
    private val scope: CoroutineScope,
    private val cacheBytes: Long,
    private val now: () -> Long,
) {
    private val mutableState = MutableStateFlow(AppState())
    private val savers = HashMap<DocumentTab, Job>()
    private val loaded = scope.launch { library.load() }
    private var openJob: Job? = null
    private var locked: PdfFile? = null

    val state: StateFlow<AppState> = mutableState.asStateFlow()

    fun open(location: String) {
        state.value.tabs.find { it.location == location }?.let { return show(it) }
        val previous = openJob
        openJob = scope.launch {
            // One at a time, so several dropped files open in order.
            previous?.join()
            loaded.join()
            if (state.value.tabs.any { it.location == location }) return@launch
            mutableState.update { it.copy(opening = true) }
            try {
                val file = files.read(location)
                openFile(location, file, null)
            } catch (failure: FileReadException) {
                fail(failure.message.orEmpty())
            } finally {
                mutableState.update { it.copy(opening = false) }
            }
        }
    }

    fun submitPassword(password: String) {
        val request = state.value.password ?: return
        val file = locked ?: return
        scope.launch { openFile(request.location, file, password) }
    }

    fun cancelPassword() {
        locked = null
        mutableState.update { it.copy(password = null) }
    }

    fun show(tab: DocumentTab?) = mutableState.update { it.copy(active = tab) }

    fun close(tab: DocumentTab) {
        mutableState.update { state ->
            val index = state.tabs.indexOf(tab)
            val tabs = state.tabs - tab
            state.copy(tabs = tabs, active = if (state.active == tab) tabs.getOrNull(index.coerceAtMost(tabs.lastIndex)) else state.active)
        }
        scope.launch { release(tab) }
    }

    fun forget(location: String) {
        scope.launch { library.forget(location) }
    }

    fun dismissError() = mutableState.update { it.copy(error = null) }

    fun fail(message: String) = mutableState.update { it.copy(error = message) }

    /** Saves reading positions and frees every document. */
    suspend fun shutDown() {
        val tabs = state.value.tabs
        mutableState.update { it.copy(tabs = emptyList(), active = null) }
        for (tab in tabs) release(tab)
    }

    private suspend fun openFile(location: String, file: PdfFile, password: String?) {
        val document = try {
            engine.open(file.bytes, password)
        } catch (failure: PdfOpenException) {
            when (failure.reason) {
                Reason.PasswordRequired, Reason.WrongPassword -> {
                    locked = file
                    val request = PasswordRequest(location, file.name, wrong = password != null)
                    mutableState.update { it.copy(password = request) }
                }
                Reason.Damaged -> fail("${file.name} is damaged or is not a PDF.")
                Reason.Unsupported -> fail("${file.name} uses a kind of protection this app cannot open.")
            }
            return
        }
        locked = null
        library.opened(location, file.name, document.pageCount, now())
        val known = library.find(location)
        val settings = library.data.value.settings
        val session = ReaderSession(
            document = document,
            parent = scope,
            name = file.name,
            initialPage = known?.page ?: 0,
            layout = LayoutOptions(settings.layoutMode, settings.coverAlone, settings.rightToLeft),
            readingMode = settings.readingMode,
            bookmarks = known?.bookmarks.orEmpty(),
            cacheBytes = cacheBytes,
        )
        val tab = DocumentTab(location, file.name, session)
        savers[tab] = scope.launch { keepSaved(tab) }
        mutableState.update { it.copy(tabs = it.tabs + tab, active = tab, password = null) }
    }

    @OptIn(FlowPreview::class)
    private suspend fun keepSaved(tab: DocumentTab) = coroutineScope {
        val reader = tab.session.store.state
        launch {
            reader.map { it.settings() }.distinctUntilChanged().drop(1).collect { attempt { library.setSettings(it) } }
        }
        launch {
            reader.map { it.currentPage to it.bookmarks }.distinctUntilChanged().drop(1).debounce(SAVE_PAUSE).collect { save(tab) }
        }
        Unit
    }

    private suspend fun release(tab: DocumentTab) {
        savers.remove(tab)?.cancel()
        save(tab)
        tab.session.close()
    }

    private suspend fun save(tab: DocumentTab) = attempt {
        val reader = tab.session.store.state.value
        library.setPage(tab.location, reader.currentPage)
        library.setBookmarks(tab.location, reader.bookmarks)
    }

    /** A full disk loses the reading position; it must not stop the reading. */
    private suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            fail("Your reading position could not be saved: ${failure.message}")
        }
    }

    private fun ReaderState.settings() =
        ReaderSettings(readingMode, layout.mode, layout.coverAlone, layout.rightToLeft)

    private companion object {
        const val SAVE_PAUSE = 500L
    }
}
