package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.ReaderSettings
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.PageShift
import io.github.nikhil914.pdfapp.editing.RestoredDraft
import io.github.nikhil914.pdfapp.editing.exchange.ExchangeException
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
import io.github.nikhil914.pdfapp.security.SecurityTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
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

enum class Answer { Save, SaveAs, Discard, Overwrite, Restore, Cancel }

/** A question that must be answered before opening, saving or closing goes on. */
class Question(val name: String, val kind: Kind) {
    enum class Kind { UnsavedChanges, ChangedOnDisk, FoundDraft, FoundOldDraft }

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
    private val security: SecurityTools,
    /** Null where the app offers no AI questions. */
    private val ai: AiConnections?,
    private val library: Library,
    val files: Files,
    private val drafts: Drafts,
    val toolbox: Toolbox,
    private val scope: CoroutineScope,
    private val cacheBytes: Long,
    /** Memory that each document may hold for undo. */
    private val historyBytes: Long = 512L shl 20,
    private val now: () -> Long,
    today: () -> String,
) {
    /** The page organizers that are open, over a document or for a new file. */
    val organizers = Organizers(engine, editor, files, this, scope, today)
    private val mutableState = MutableStateFlow(AppState())
    private val watchers = HashMap<DocumentTab, Job>()
    private val questions = Mutex()
    private val loaded = scope.launch {
        library.load()
        toolbox.load()
        ai?.load()
    }
    private var openJob: Job? = null
    private var locked: Opening? = null
    private var draftsFailed = false

    val state: StateFlow<AppState> = mutableState.asStateFlow()

    init {
        scope.launch {
            loaded.join()
            @OptIn(FlowPreview::class)
            toolbox.settings.drop(1).debounce(SAVE_PAUSE).collect { saveTools() }
        }
    }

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
                val draft = attempt(DRAFT_UNREADABLE) { drafts.find(location, file.bytes) }
                if (draft != null) {
                    val kind = if (draft.originChanged) Question.Kind.FoundOldDraft else Question.Kind.FoundDraft
                    when (ask(file.name, kind)) {
                        Answer.Restore -> return@launch openFile(Opening(location, file, draft), null)
                        Answer.Discard -> attempt(DRAFT_UNREADABLE) { drafts.discard(location) }
                        else -> return@launch
                    }
                }
                openFile(Opening(location, file, null), null)
            } catch (failure: FileAccessException) {
                val kept = attempt(DRAFT_UNREADABLE) { location in drafts.locations() } == true
                fail(failure.message.orEmpty() + if (kept) " Your unsaved changes to it are kept until you open it again." else "")
            } finally {
                mutableState.update { it.copy(opening = false) }
            }
        }
    }

    /** Opens every document that was still unsaved when the app last stopped. */
    fun recover() {
        scope.launch { attempt(DRAFT_UNREADABLE) { drafts.locations() }?.forEach(::open) }
    }

    /** Backs up unsaved changes at once, for when the system may stop the app. */
    fun keepDrafts() {
        for (tab in state.value.tabs) {
            scope.launch {
                val (location, origin) = tab.origin.value
                backUp { drafts.save(location, origin, tab.editor) }
            }
        }
    }

    fun pick() {
        scope.launch { files.pickDocuments().forEach(::open) }
    }

    fun submitPassword(password: String) {
        val opening = locked ?: return
        scope.launch { openFile(opening, password) }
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
        scope.launch {
            library.forget(location)
            if (state.value.tabs.none { it.location == location }) attempt(DRAFT_UNREADABLE) { drafts.discard(location) }
        }
    }

    /** Asks where to save [text] and writes it there. */
    fun exportText(name: String, text: String) {
        scope.launch {
            try {
                files.pickSave(name)?.let { files.write(it, text.encodeToByteArray()) }
            } catch (failure: FileAccessException) {
                fail(failure.message.orEmpty())
            }
        }
    }

    /** Asks for a file and hands its text to [read], which returns what to tell the user. */
    fun importText(endings: List<String>, read: (String) -> String) {
        scope.launch {
            try {
                val location = files.pickOther(endings) ?: return@launch
                fail(read(files.read(location).bytes.decodeToString()))
            } catch (failure: FileAccessException) {
                fail(failure.message.orEmpty())
            } catch (failure: ExchangeException) {
                fail(failure.message.orEmpty())
            }
        }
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
        saveTools()
        return true
    }

    private suspend fun saveTools() {
        attempt("Your tool settings could not be saved") { toolbox.save(toolbox.settings.value) }
    }

    private suspend fun mayClose(tab: DocumentTab): Boolean {
        if (!commit(tab)) return false
        if (!tab.editor.state.value.isModified) return true
        show(tab)
        return when (ask(tab.name, Question.Kind.UnsavedChanges)) {
            Answer.Save -> saveNow(tab)
            Answer.Discard -> true
            else -> false
        }
    }

    private suspend fun ask(name: String, kind: Question.Kind): Answer = questions.withLock {
        val question = Question(name, kind)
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
            when (ask(tab.name, Question.Kind.ChangedOnDisk)) {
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
        attempt(PLACE_UNSAVED) { library.opened(location, name, tab.session.store.state.value.pageCount, now()) }
        savePlace(tab)
        return true
    }

    private suspend fun write(tab: DocumentTab, location: String): Boolean {
        if (tab.state.value.saving) return false
        tab.mutableState.update { it.copy(saving = true) }
        try {
            val version = tab.editor.state.value
            val bytes = tab.editor.current().bytes
            files.write(location, bytes)
            tab.version = files.version(location)
            tab.editor.markSaved(version)
            tab.savedFile = version.file
            val (oldLocation) = tab.origin.value
            tab.origin.value = location to drafts.origin(bytes, version.file)
            if (oldLocation != location) attempt(DRAFT_UNREADABLE) { drafts.discard(oldLocation) }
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

    /** @param file what is on disk now */
    private class Opening(val location: String, val file: PdfFile, val draft: RestoredDraft?)

    private suspend fun openFile(opening: Opening, password: String?) {
        val location = opening.location
        val file = opening.file
        val draft = opening.draft
        val content = DocumentFile(draft?.bytes ?: file.bytes, password)
        val document = try {
            engine.open(content.bytes, password)
        } catch (failure: PdfOpenException) {
            when (failure.reason) {
                Reason.PasswordRequired, Reason.WrongPassword -> {
                    locked = opening
                    val request = PasswordRequest(location, file.name, wrong = password != null)
                    mutableState.update { it.copy(password = request) }
                }
                Reason.Damaged -> fail("${file.name} is damaged or is not a PDF.")
                Reason.Unsupported -> fail("${file.name} uses a kind of protection this app cannot open.")
            }
            return
        }
        locked = null
        attempt(PLACE_UNSAVED) { library.opened(location, file.name, document.pageCount, now()) }
        val known = library.find(location)
        val settings = library.data.value.settings
        val session = session(
            document,
            file.name,
            (known?.page ?: 0).coerceIn(0, (document.pageCount - 1).coerceAtLeast(0)),
            LayoutOptions(settings.layoutMode, settings.coverAlone, settings.rightToLeft),
            settings,
            known?.bookmarks.orEmpty().filter { it < document.pageCount },
        )
        val changed = draft?.bytes != null
        val editor = DocumentEditor(content, annotator, historyBytes, saved = !changed)
        val toolsJob = SupervisorJob(scope.coroutineContext[Job])
        val tab = DocumentTab(
            initial = TabState(location, file.name, session),
            editor = editor,
            tools = toolbox.tools(editor),
            security = security.storeFor(editor, CoroutineScope(scope.coroutineContext + toolsJob)),
            assistant = { tab -> ai?.let { assistantFor(tab, it, CoroutineScope(scope.coroutineContext + toolsJob)) } },
            // An edited copy of an older file must not replace the newer one without a question.
            version = if (changed && draft.originChanged) OTHER_VERSION else files.version(location),
            savedFile = content.takeUnless { changed },
            origin = location to drafts.origin(file.bytes, content),
        )
        watchers[tab] = scope.launch { watch(tab, draft) }.apply { invokeOnCompletion { toolsJob.cancel() } }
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
    private suspend fun watch(tab: DocumentTab, draft: RestoredDraft?) = coroutineScope {
        val reader = tab.state.map { it.session }.distinctUntilChanged().flatMapLatest { it.store.state }
        launch {
            tab.editor.load()
            // Before drafts are kept again, or the one just found would be dropped as out of date.
            if (draft != null) restore(tab, draft)
            tab.origin.collectLatest { (location, origin) -> drafts.keep(location, origin, tab.editor, ::draftFailed) }
        }
        launch { followFile(tab) }
        launch {
            reader.map { it.settings() }.distinctUntilChanged().drop(1).collect { attempt(PLACE_UNSAVED) { library.setSettings(it) } }
        }
        launch {
            reader.map { it.currentPage to it.bookmarks }.distinctUntilChanged().drop(1).debounce(SAVE_PAUSE)
                .collect { savePlace(tab) }
        }
        Unit
    }

    private fun restore(tab: DocumentTab, draft: RestoredDraft) {
        val restored = tab.editor.restore(draft, tab.session.store.state.value.pageCount)
        if (draft.bytes == null && !restored) {
            fail("The unsaved changes were made to an earlier version of ${tab.name} and do not fit this one.")
        }
    }

    /** Says it once, not at every change. */
    private fun draftFailed(failure: Exception) {
        if (draftsFailed) return
        draftsFailed = true
        fail("Unsaved changes cannot be backed up while you work, so save often. ${failure.message.orEmpty()}")
    }

    private suspend fun backUp(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            draftFailed(failure)
        }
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
            val cleared = tab.editor.state.value.clearedHistory
            tab.assistant?.documentChanged(state.pageCount, forget = cleared != tab.seenClearedHistory, follow = ::follow)
            tab.seenClearedHistory = cleared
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
        // By now the changes are saved, or were given up.
        attempt(DRAFT_UNREADABLE) { drafts.discard(tab.origin.value.first) }
        savePlace(tab)
        tab.session.close()
    }

    private suspend fun savePlace(tab: DocumentTab) = attempt(PLACE_UNSAVED) {
        // A page number of an unsaved version can mean another page in the file on disk.
        if (tab.editor.state.value.file !== tab.savedFile) return@attempt
        val reader = tab.session.store.state.value
        library.setPage(tab.location, reader.currentPage)
        library.setBookmarks(tab.location, reader.bookmarks)
    }

    /** A full disk loses what [block] keeps; it must not stop the reading. */
    private suspend fun <T> attempt(problem: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            fail("$problem: ${failure.message}")
            null
        }

    private fun ReaderState.settings() = ReaderSettings(readingMode, layout.mode, layout.coverAlone, layout.rightToLeft)

    private companion object {
        const val SAVE_PAUSE = 500L
        const val OTHER_VERSION = "changed since the draft"
        const val PLACE_UNSAVED = "Your reading position could not be saved"
        const val DRAFT_UNREADABLE = "The backup of unsaved changes could not be used"
    }
}
