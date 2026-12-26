package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.ReaderSettings
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.PageShift
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PasswordRequest(val location: String, val name: String, val wrong: Boolean)

enum class Answer { Save, SaveAs, Discard, Overwrite, Cancel }

/** A question that must be answered before saving or closing goes on. */
class Question(val tab: DocumentTab, val kind: Kind) {
    enum class Kind { UnsavedChanges, ChangedOnDisk }

    private val answer = CompletableDeferred<Answer>()

    fun answer(answer: Answer) {
        this.answer.complete(answer)
    }

    internal suspend fun await() = answer.await()
}

data class AppState(
    val tabs: List<DocumentTab> = emptyList(),
    /** The open tab, or null while the library is shown. */
    val active: DocumentTab? = null,
    val opening: Boolean = false,
    val password: PasswordRequest? = null,
    val question: Question? = null,
    val error: String? = null,
)

/** Open documents and what connects them to files and the library. [scope] must run on the UI thread. */
class AppStore(
    private val engine: PdfEngine,
    private val annotator: PdfAnnotator,
    editor: PdfPageEditor,
    private val library: Library,
    private val files: Files,
    private val scope: CoroutineScope,
    private val cacheBytes: Long,
    private val now: () -> Long,
    today: () -> String,
) {
    /** The page organizers that are open, over a document or for a new file. */
    val organizers = Organizers(engine, editor, files, this, scope, today)
    private val mutableState = MutableStateFlow(AppState())
    private val watchers = HashMap<DocumentTab, Job>()
    private val questions = Mutex()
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
            } catch (failure: FileAccessException) {
                fail(failure.message.orEmpty())
            } finally {
                mutableState.update { it.copy(opening = false) }
            }
        }
    }

    fun pick() {
        scope.launch { files.pickDocuments().forEach(::open) }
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

    /** Closes [tab], first asking what to do with unsaved changes. */
    fun close(tab: DocumentTab) {
        scope.launch { if (mayClose(tab)) remove(tab) }
    }

    fun undo(tab: DocumentTab) {
        organizers.of(tab)?.let { return it.store.undo() }
        scope.launch {
            tab.commitPending()
            tab.editor.undo()
        }
    }

    fun redo(tab: DocumentTab) {
        organizers.of(tab)?.let { return it.store.redo() }
        scope.launch {
            tab.commitPending()
            tab.editor.redo()
        }
    }

    fun save(tab: DocumentTab) {
        scope.launch { saveNow(tab) }
    }

    fun saveAs(tab: DocumentTab) {
        scope.launch { saveAsNow(tab) }
    }

    /**
     * Writes new files next to no particular document: asks for a name when there is one, and for a
     * folder when there are several. True when all were written.
     */
    suspend fun export(documents: List<PdfFile>): Boolean {
        try {
            if (documents.size == 1) {
                val location = files.pickSave(documents.single().name) ?: return false
                files.write(location, documents.single().bytes)
            } else {
                val folder = files.pickFolder() ?: return false
                documents.forEach { files.create(folder, it.name, it.bytes) }
            }
            return true
        } catch (failure: FileAccessException) {
            fail(failure.message.orEmpty())
            return false
        }
    }

    fun forget(location: String) {
        scope.launch { library.forget(location) }
    }

    fun dismissError() = mutableState.update { it.copy(error = null) }

    fun fail(message: String) = mutableState.update { it.copy(error = message) }

    /** Asks about unsaved changes, then closes every tab. False when the user chose to stay. */
    suspend fun shutDown(): Boolean {
        if (organizers.of(null)?.store?.state?.value?.isChanged == true) {
            show(null)
            fail("The new document is not saved yet. Save it or close it first.")
            return false
        }
        for (tab in state.value.tabs) if (!mayClose(tab)) return false
        for (tab in state.value.tabs) remove(tab)
        return true
    }

    private suspend fun mayClose(tab: DocumentTab): Boolean {
        if (!commit(tab)) return false
        if (!tab.editor.state.value.isModified) return true
        show(tab)
        return when (ask(tab, Question.Kind.UnsavedChanges)) {
            Answer.Save -> saveNow(tab)
            Answer.Discard -> true
            else -> false
        }
    }

    private suspend fun ask(tab: DocumentTab, kind: Question.Kind): Answer = questions.withLock {
        val question = Question(tab, kind)
        mutableState.update { it.copy(question = question) }
        try {
            question.await()
        } finally {
            mutableState.update { it.copy(question = null) }
        }
    }

    private suspend fun commit(tab: DocumentTab): Boolean {
        if (!organizers.commit(tab)) {
            show(tab)
            return false
        }
        tab.commitPending()
        return true
    }

    private suspend fun saveNow(tab: DocumentTab): Boolean {
        if (!commit(tab)) return false
        if (!tab.editor.state.value.isModified) return true
        val onDisk = files.version(tab.location)
        if (onDisk != null && tab.version != null && onDisk != tab.version) {
            when (ask(tab, Question.Kind.ChangedOnDisk)) {
                Answer.Overwrite -> Unit
                Answer.SaveAs -> return saveAsNow(tab)
                else -> return false
            }
        }
        return write(tab, tab.location)
    }

    private suspend fun saveAsNow(tab: DocumentTab): Boolean {
        if (!commit(tab)) return false
        val location = files.pickSave(tab.name) ?: return false
        if (state.value.tabs.any { it !== tab && it.location == location }) {
            fail("That file is open in another tab. Close it first or choose another name.")
            return false
        }
        if (!write(tab, location)) return false
        val name = files.name(location)
        tab.mutableState.update { it.copy(location = location, name = name) }
        attempt { library.opened(location, name, tab.session.store.state.value.pageCount, now()) }
        savePlace(tab)
        return true
    }

    private suspend fun write(tab: DocumentTab, location: String): Boolean {
        if (tab.state.value.saving) return false
        tab.mutableState.update { it.copy(saving = true) }
        try {
            val version = tab.editor.state.value
            files.write(location, tab.editor.current().bytes)
            tab.version = files.version(location)
            tab.editor.markSaved(version)
            tab.savedFile = version.file
        } catch (failure: FileAccessException) {
            fail(failure.message.orEmpty())
            return false
        } catch (failure: PdfEditException) {
            fail(failure.message.orEmpty())
            return false
        } finally {
            tab.mutableState.update { it.copy(saving = false) }
        }
        savePlace(tab)
        return true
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
        attempt { library.opened(location, file.name, document.pageCount, now()) }
        val known = library.find(location)
        val settings = library.data.value.settings
        val session = session(
            document,
            file.name,
            known?.page ?: 0,
            LayoutOptions(settings.layoutMode, settings.coverAlone, settings.rightToLeft),
            settings,
            known?.bookmarks.orEmpty(),
        )
        val editor = DocumentEditor(DocumentFile(file.bytes, password), annotator)
        val tab = DocumentTab(TabState(location, file.name, session), editor, files.version(location))
        watchers[tab] = scope.launch { watch(tab) }
        mutableState.update { it.copy(tabs = it.tabs + tab, active = tab, password = null) }
    }

    private fun session(
        document: PdfDocumentHandle,
        name: String,
        page: Int,
        layout: LayoutOptions,
        settings: ReaderSettings,
        bookmarks: List<Int>,
    ) = ReaderSession(document, scope, name, page, layout, settings.readingMode, bookmarks, cacheBytes)

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private suspend fun watch(tab: DocumentTab) = coroutineScope {
        val reader = tab.state.map { it.session }.distinctUntilChanged().flatMapLatest { it.store.state }
        launch { tab.editor.load() }
        launch { followFile(tab) }
        launch {
            reader.map { it.settings() }.distinctUntilChanged().drop(1).collect { attempt { library.setSettings(it) } }
        }
        launch {
            reader.map { it.currentPage to it.bookmarks }.distinctUntilChanged().drop(1).debounce(SAVE_PAUSE)
                .collect { savePlace(tab) }
        }
        Unit
    }

    /** Opens the file again whenever the editor swaps it. */
    private suspend fun followFile(tab: DocumentTab) = coroutineScope {
        val changes = Channel<Pair<DocumentFile, PageShift?>>(Channel.UNLIMITED)
        // Taken down at once, because a missed step would move bookmarks to the wrong pages.
        launch {
            tab.editor.state.map { it.file to it.shift }.distinctUntilChanged { old, new -> old.first === new.first }.drop(1)
                .collect { changes.send(it) }
        }
        for (first in changes) {
            val steps = mutableListOf(first)
            while (true) steps += changes.tryReceive().getOrNull() ?: break
            reopen(tab, steps.last().first, steps.map { it.second })
        }
    }

    private suspend fun reopen(tab: DocumentTab, file: DocumentFile, shifts: List<PageShift?>) {
        val document = try {
            engine.open(file.bytes, file.password)
        } catch (failure: PdfOpenException) {
            fail("The changed document could not be shown (${failure.reason}). Undo the last step to go on.")
            return
        }
        val old = tab.session
        val state = old.store.state.value
        fun follow(page: Int): Int? = shifts.fold<PageShift?, Int?>(page) { at, shift ->
            if (at == null || shift == null) at else shift.follow(at)
        }
        // When the page itself is gone, the nearest one before it is the least surprising place.
        val page = (state.currentPage downTo 0).firstNotNullOfOrNull(::follow) ?: 0
        val next = session(document, tab.name, page, state.layout, state.settings(), state.bookmarks.mapNotNull(::follow).sorted())
        try {
            next.continueFrom(old, page)
            tab.mutableState.update { it.copy(session = next) }
        } finally {
            withContext(NonCancellable) { (if (tab.session === next) old else next).close() }
        }
    }

    private suspend fun remove(tab: DocumentTab) {
        mutableState.update { state ->
            val index = state.tabs.indexOf(tab)
            if (index < 0) return@update state
            val tabs = state.tabs - tab
            state.copy(tabs = tabs, active = if (state.active == tab) tabs.getOrNull(index.coerceAtMost(tabs.lastIndex)) else state.active)
        }
        // Null when it is already being closed.
        val watcher = watchers.remove(tab) ?: return
        organizers.close(tab)
        watcher.cancelAndJoin()
        savePlace(tab)
        tab.session.close()
    }

    private suspend fun savePlace(tab: DocumentTab) = attempt {
        // A page number of an unsaved version can mean another page in the file on disk.
        if (tab.editor.state.value.file !== tab.savedFile) return@attempt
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

    private fun ReaderState.settings() = ReaderSettings(readingMode, layout.mode, layout.coverAlone, layout.rightToLeft)

    private companion object {
        const val SAVE_PAUSE = 500L
    }
}
