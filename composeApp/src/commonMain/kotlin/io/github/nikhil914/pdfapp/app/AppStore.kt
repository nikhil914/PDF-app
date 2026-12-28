package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.assist.OcrProvider
import io.github.nikhil914.pdfapp.assist.RecognitionTools
import io.github.nikhil914.pdfapp.assist.TextRecognition
import io.github.nikhil914.pdfapp.data.Appearance
import io.github.nikhil914.pdfapp.data.HomeSettings
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.ReaderSettings
import io.github.nikhil914.pdfapp.data.RecentFile
import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.PageShift
import io.github.nikhil914.pdfapp.editing.RestoredDraft
import io.github.nikhil914.pdfapp.editing.exchange.ExchangeException
import io.github.nikhil914.pdfapp.editing.tools.ToolSettings
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.nikhil914.pdfapp.library.HomeTool
import io.github.nikhil914.pdfapp.organizer.FileKind
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.reader.ReaderState
import io.github.nikhil914.pdfapp.scan.ScanStore
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.speech.Narrator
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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

/** Something to tell the user, with the one step that helps most. */
class Problem(
    val text: String,
    val title: String? = null,
    /** What the button for [onAction] says; null when there is nothing to do but read it. */
    val action: String? = null,
    val damaged: Boolean = false,
    val onAction: () -> Unit = {},
)

data class AppState(
    /** The library has been read, so the start page can say what is in it. */
    val ready: Boolean = false,
    val tabs: List<DocumentTab> = emptyList(),
    /** The open tab, or null while the library is shown. */
    val active: DocumentTab? = null,
    /** Kept while a tab that is not in it is shown. */
    val sideBySide: SideBySide? = null,
    /** The settings lie over the start page. */
    val settings: Boolean = false,
    val opening: Boolean = false,
    val password: PasswordRequest? = null,
    val question: Question? = null,
    val problem: Problem? = null,
    /** Taken off the start page just now, and still easy to bring back. */
    val removed: RecentFile? = null,
) {
    val error: String? get() = problem?.text

    /** The side by side view when it is on screen. */
    val pair: SideBySide? get() = sideBySide?.takeIf { active != null && active in it }

    /** The session of [tab] that is on screen, or its own one when it is not. */
    internal fun sessionOf(tab: DocumentTab): ReaderSession = tab.state.value.sessionAt(again = sideBySide?.inUse == Side(tab, again = true))
}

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
    /** Null where files cannot be opened again, which leaves the start page without them. */
    val previews: Previews? = null,
    /** Null where nothing can be read aloud. */
    speech: SpeechTools? = null,
    /** Null where the app cannot read scans. */
    ocr: OcrProvider? = null,
    private val scanning: ScanTools = ScanTools(),
) {
    private val recognition = ocr?.let { RecognitionTools(it, engine, editor) }

    /** The page organizers that are open, over a document or for a new file. */
    val organizers = Organizers(engine, editor, files, this, scope, today)
    val narrator: Narrator? = speech?.let { Narrator(it.engine, it.storage, scope) }

    /** The scan that is under way, if there is one. */
    val scans = ScanStore(AppScanHost(scanning.camera, files, this, today), editor, scanning.storage, scope)
    private val mutableState = MutableStateFlow(AppState())
    val sideBySide = SideBySideStore(mutableState, scope, files, ::open)
    private val watchers = HashMap<DocumentTab, Job>()
    private val questions = Mutex()
    private val loaded = scope.launch {
        library.load()
        toolbox.load()
        ai?.load()
        mutableState.update { it.copy(ready = true) }
        previews?.keepOnly(library.data.value.recent.map { it.location })
        letGoOfFiles()
    }
    private val previewJobs = HashMap<String, Job>()
    private var removedFrom = 0

    /** The tool that was chosen on the start page for a file that is still being opened. */
    private var waiting: Pair<String, HomeTool>? = null

    /** Where a scan was just saved, until it is open. */
    private var scanned: String? = null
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
        state.value.tabs.find { it.location == location }?.let {
            show(it)
            return begin(it)
        }
        val previous = openJob
        openJob = scope.launch {
            // One at a time, so several dropped files open in order.
            previous?.join()
            loaded.join()
            if (state.value.tabs.any { it.location == location }) return@launch
            mutableState.update { it.copy(opening = true) }
            try {
                val file = read(location)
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
                val kept = attempt(DRAFT_UNREADABLE) { location in drafts.locations() }
                val text = failure.message.orEmpty() + if (kept == true) " Your unsaved changes to it are kept until you open it again." else ""
                // Taking it off the list would give up its unsaved changes too, so it must be certain that there are none.
                if (kept == false && library.find(location) != null) {
                    report(Problem(text, CANNOT_OPEN, "Remove from the list") { forget(location) })
                } else {
                    report(Problem(text, CANNOT_OPEN, CHOOSE_ANOTHER, onAction = ::pick))
                }
            } finally {
                mutableState.update { it.copy(opening = false) }
                if (locked == null && waiting?.first == location) waiting = null
                if (locked == null) sideBySide.forget(location)
            }
        }
    }

    private suspend fun read(location: String): PdfFile =
        if (location == SAMPLE) PdfFile("Welcome.pdf", Res.readBytes("files/welcome.pdf")) else files.read(location)

    /** Opens the document that comes with the app, for trying things out. */
    fun openSample() = open(SAMPLE)

    /** Starts [tool] from the start page: first the user chooses files, then the tool opens with them. */
    fun start(tool: HomeTool) {
        when (tool) {
            HomeTool.Scan -> {
                show(null)
                scans.start()
            }
            HomeTool.Combine, HomeTool.Pictures -> {
                show(null)
                organizers.open(null, if (tool == HomeTool.Combine) FileKind.Pdf else FileKind.Image)
            }
            else -> scope.launch {
                val chosen = files.pickDocuments()
                val first = chosen.firstOrNull() ?: return@launch
                waiting = first to tool
                // The tool is for one file. The others open behind it.
                (chosen.drop(1) + first).forEach(::open)
            }
        }
    }

    /** Goes on with the tool that [tab] was opened for, if there is one. */
    private fun begin(tab: DocumentTab) {
        val (location, tool) = waiting ?: return
        if (location != tab.location) return
        waiting = null
        scope.launch {
            val started = withTimeoutOrNull(READING) {
                if (tool == HomeTool.Organize || tool == HomeTool.Shrink) {
                    tab.editor.state.first { it.canEdit }
                    organizers.open(tab, shrink = tool == HomeTool.Shrink)
                    true
                } else {
                    val security = tab.security.state.first { it.details != null }
                    val allowed = if (tool == HomeTool.Sign) security.canChange else security.canProtect
                    if (allowed) tab.security.show(if (tool == HomeTool.Sign) SecurityDialog.Signatures else SecurityDialog.Protection)
                    allowed
                }
            }
            if (started != true && tab in state.value.tabs) fail("${tab.name} does not allow this change, so it is open for reading only.")
        }
    }

    /** Opens again what was open when the system stopped the app, with [active] in front, or the start page. */
    fun reopen(locations: List<String>, active: String?) {
        locations.forEach(::open)
        val last = openJob
        scope.launch {
            last?.join()
            show(state.value.tabs.find { it.location == active })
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
        locked?.let { sideBySide.forget(it.location) }
        locked = null
        waiting = null
        mutableState.update { it.copy(password = null) }
    }

    fun show(tab: DocumentTab?) {
        val pair = state.value.pair
        if (pair != null && tab === pair.other.tab && tab !== pair.inUse.tab && sideBySide.use(!pair.secondInUse)) return
        mutableState.update { state ->
            val kept = state.sideBySide?.let { if (tab === it.other.tab && tab !== it.inUse.tab) it.copy(secondInUse = !it.secondInUse) else it }
            state.copy(active = tab, settings = false, sideBySide = kept)
        }
    }

    fun showSettings() = mutableState.update { it.copy(active = null, settings = true) }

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

    /** Asks where to keep a new scan, writes it there and opens it. False when it was not written. */
    internal suspend fun saveScan(document: PdfFile): Boolean {
        try {
            val location = files.pickSave(document.name) ?: return false
            if (state.value.tabs.any { it.location == location }) {
                fail("That file is open in another tab. Close it first or choose another name.")
                return false
            }
            files.write(location, document.bytes)
            scanned = location
            open(location)
            return true
        } catch (failure: FileAccessException) {
            fail(failure.message.orEmpty())
            return false
        }
    }

    /** Takes a file off the start page. Until [settleRemoval], [undoRemoval] brings it back as it was. */
    fun forget(location: String) {
        scope.launch {
            cleanUpRemoved()
            val recent = library.data.value.recent
            val file = recent.find { it.location == location } ?: return@launch
            removedFrom = recent.indexOf(file)
            attempt(PLACE_UNSAVED) { library.forget(location) }
            mutableState.update { it.copy(removed = file) }
        }
    }

    fun undoRemoval() {
        val file = state.value.removed ?: return
        mutableState.update { it.copy(removed = null) }
        scope.launch { attempt(PLACE_UNSAVED) { library.restore(file, removedFrom) } }
    }

    /** Lets go of what was kept for bringing a removed file back. */
    fun settleRemoval() {
        scope.launch { cleanUpRemoved() }
    }

    private suspend fun cleanUpRemoved() {
        val location = state.value.removed?.location ?: return
        mutableState.update { it.copy(removed = null) }
        if (library.find(location) != null || state.value.tabs.any { it.location == location }) return
        attempt(DRAFT_UNREADABLE) { drafts.discard(location) }
        previewJobs.remove(location)?.cancelAndJoin()
        previews?.remove(location)
        letGoOfFiles()
    }

    /** Only what is on the start page, open or not saved yet is ever read again. */
    private suspend fun letGoOfFiles() {
        val unsaved = attempt(DRAFT_UNREADABLE) { drafts.locations() } ?: return
        files.keepOnly(library.data.value.recent.map { it.location } + mutableState.value.tabs.map { it.location } + unsaved)
    }

    fun setFavourite(location: String, favourite: Boolean) {
        scope.launch { attempt(PLACE_UNSAVED) { library.setFavourite(location, favourite) } }
    }

    fun setHome(home: HomeSettings) {
        scope.launch { attempt(PLACE_UNSAVED) { library.setHome(home) } }
    }

    fun setAppearance(appearance: Appearance) {
        scope.launch { attempt(PLACE_UNSAVED) { library.setAppearance(appearance) } }
    }

    /** Sets the colours that documents open with. Those that are open keep theirs. */
    fun setReadingMode(mode: ReadingMode) {
        scope.launch { attempt(PLACE_UNSAVED) { library.setSettings(library.data.value.settings.copy(readingMode = mode)) } }
    }

    /** Changes what the annotation tools share, in open documents too. */
    fun changeTools(change: (ToolSettings) -> ToolSettings) {
        val changed = change(toolbox.settings.value)
        for (tab in state.value.tabs) tab.tools.change(change(tab.tools.state.value.settings))
        toolbox.change(changed)
    }

    fun clearPreviews() {
        scope.launch {
            previewJobs.values.toList().forEach { it.cancelAndJoin() }
            previews?.clear()
        }
    }

    fun finishIntroduction() {
        scope.launch { attempt(PLACE_UNSAVED) { library.setIntroduced() } }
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
    fun importText(endings: List<String>, read: suspend (String) -> String) {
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

    fun dismissError() = mutableState.update { it.copy(problem = null) }

    fun fail(message: String) = report(Problem(message))

    fun report(problem: Problem) = mutableState.update { it.copy(problem = problem) }

    /** Asks about unsaved changes, then closes every tab. False when the user chose to stay. */
    suspend fun shutDown(): Boolean {
        if (organizers.of(null)?.store?.state?.value?.isChanged == true) {
            show(null)
            fail("The new document is not saved yet. Save it or close it first.")
            return false
        }
        for (tab in state.value.tabs) if (!mayClose(tab)) return false
        for (tab in state.value.tabs) remove(tab)
        cleanUpRemoved()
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
        if (tab.location == SAMPLE) return saveAsNow(tab)
        if (changedOnDisk(tab)) {
            when (ask(tab.name, Question.Kind.ChangedOnDisk)) {
                Answer.Overwrite -> Unit
                Answer.SaveAs -> return saveAsNow(tab)
                else -> return false
            }
        }
        return write(tab, tab.location)
    }

    /** Whether another program changed the file since this app last read or wrote it. */
    private suspend fun changedOnDisk(tab: DocumentTab): Boolean {
        if (tab.version == OTHER_VERSION) return true
        // Android may give a file a new time after writing it, or keep the old time after another app wrote it, so the content decides.
        val onDisk = try {
            files.read(tab.location).bytes
        } catch (_: FileAccessException) {
            val version = files.version(tab.location)
            return version != null && tab.version != null && version != tab.version
        }
        return !drafts.isOrigin(onDisk, tab.origin.value.second)
    }

    private suspend fun saveAsNow(tab: DocumentTab): Boolean {
        if (!commit(tab)) return false
        val location = files.pickSave(tab.name) ?: return false
        if (state.value.tabs.any { it !== tab && it.location == location }) {
            val text = "That file is open in another tab. Close it first or choose another name."
            report(Problem(text, NOT_SAVED, "Choose another name") { saveAs(tab) })
            return false
        }
        if (!write(tab, location)) return false
        val name = files.name(location)
        tab.mutableState.update { it.copy(location = location, name = name) }
        // Both places of a document that is shown twice.
        with(tab.state.value) { listOfNotNull(session, second) }.forEach { it.store.rename(name) }
        attempt(PLACE_UNSAVED) {
            library.opened(location, name, tab.session.store.state.value.pageCount, now(), locked = tab.editor.state.value.file.password != null)
        }
        savePlace(tab)
        return true
    }

    private suspend fun write(tab: DocumentTab, location: String): Boolean {
        if (tab.state.value.saving) return false
        tab.mutableState.update { it.copy(saving = true) }
        try {
            val version = tab.editor.state.value
            val file = tab.editor.current()
            val bytes = file.bytes
            files.write(location, bytes)
            tab.version = files.version(location)
            tab.editor.markSaved(version)
            tab.savedFile = version.file
            val (oldLocation) = tab.origin.value
            tab.origin.value = location to drafts.origin(bytes, version.file)
            if (oldLocation != location) attempt(DRAFT_UNREADABLE) { drafts.discard(oldLocation) }
            attempt(PLACE_UNSAVED) { library.setLocked(location, file.password != null) }
            renewPreview(location, file)
        } catch (failure: FileAccessException) {
            report(Problem(failure.message.orEmpty(), NOT_SAVED, "Save as…") { saveAs(tab) })
            return false
        } catch (failure: PdfEditException) {
            report(Problem(failure.message.orEmpty(), NOT_SAVED))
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
                Reason.Damaged -> report(Problem("${file.name} is damaged or is not a PDF.", CANNOT_OPEN, CHOOSE_ANOTHER, damaged = true, onAction = ::pick))
                Reason.Unsupported ->
                    report(Problem("${file.name} uses a kind of protection this app cannot open.", CANNOT_OPEN, CHOOSE_ANOTHER, onAction = ::pick))
            }
            return
        }
        locked = null
        attempt(PLACE_UNSAVED) { library.opened(location, file.name, document.pageCount, now(), locked = password != null) }
        // Unsaved changes are not what the file on disk looks like.
        if (password != null) preview(location) { previews?.remove(location) } else if (draft?.bytes == null) preview(location) { previews?.keep(location, document) }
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
            recognition = recognition?.let { TextRecognition(editor, it, CoroutineScope(scope.coroutineContext + toolsJob)) },
            assistant = { tab ->
                ai?.let { assistantFor(tab, it, CoroutineScope(scope.coroutineContext + toolsJob)) { state.value.sessionOf(tab) } }
            },
            // An edited copy of an older file must not replace the newer one without a question.
            version = if (changed && draft.originChanged) OTHER_VERSION else if (location == SAMPLE) null else files.version(location),
            savedFile = content.takeUnless { changed },
            origin = location to drafts.origin(file.bytes, content),
        )
        watchers[tab] = scope.launch { watch(tab, draft) }.apply { invokeOnCompletion { toolsJob.cancel() } }
        mutableState.update { it.copy(tabs = it.tabs + tab, password = null) }
        if (!sideBySide.arrived(tab)) show(tab)
        begin(tab)
        if (scanned == location) {
            scanned = null
            scanning.onScanned(tab)
        }
    }

    /** One picture of a file at a time, and the newest wins. */
    private fun preview(location: String, work: suspend () -> Unit) {
        if (previews == null) return
        val previous = previewJobs[location]
        previewJobs[location] = scope.launch {
            previous?.cancelAndJoin()
            work()
        }
    }

    /** After saving, the old picture may show what was just removed or locked. */
    private fun renewPreview(location: String, file: DocumentFile) = preview(location) {
        previews?.remove(location)
        if (file.password != null || file.bytes.size > LARGE) return@preview
        val document = try {
            engine.open(file.bytes)
        } catch (_: PdfOpenException) {
            return@preview
        }
        try {
            previews?.keep(location, document)
        } finally {
            withContext(NonCancellable) { document.close() }
        }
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
        val reader = combine(state, tab.state) { app, _ -> app.sessionOf(tab) }.distinctUntilChanged().flatMapLatest { it.store.state }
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
        launch { tab.state.map { it.session to it.second }.distinctUntilChanged().collectLatest { (one, other) -> if (other != null) shareBookmarks(one, other) } }
        launch {
            reader.map { it.currentPage to it.bookmarks }.distinctUntilChanged().drop(1).debounce(SAVE_PAUSE)
                .collect { savePlace(tab) }
        }
        Unit
    }

    /** Both places in a document have the same bookmarks. */
    private suspend fun shareBookmarks(one: ReaderSession, other: ReaderSession): Unit = coroutineScope {
        for ((from, to) in listOf(one to other, other to one)) launch {
            from.store.state.map { it.bookmarks }.distinctUntilChanged().drop(1).collect { to.store.dispatch(ReaderAction.SetBookmarks(it)) }
        }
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

    private suspend fun reopen(tab: DocumentTab, file: DocumentFile, shifts: List<PageShift?>): Unit = tab.views.withLock {
        val document = try {
            engine.open(file.bytes, file.password)
        } catch (failure: PdfOpenException) {
            val text = "The changed document could not be shown (${failure.reason}). Undo the last step to go on."
            report(Problem(text, "The pages could not be drawn", "Undo") { undo(tab) })
            return@withLock
        }
        val old = tab.session
        val state = old.store.state.value
        fun follow(page: Int): Int? = shifts.fold<PageShift?, Int?>(page) { at, shift ->
            if (at == null || shift == null) at else shift.follow(at)
        }
        // When the page itself is gone, the nearest one before it is the least surprising place.
        fun followOrBefore(page: Int): Int = (page downTo 0).firstNotNullOfOrNull(::follow) ?: 0
        val page = followOrBefore(state.currentPage)
        val next = session(document, tab.name, page, state.layout, state.settings(), state.bookmarks.mapNotNull(::follow).sorted())
        val oldSecond = tab.state.value.second
        val nextSecond = oldSecond?.let { next.secondView(it, followOrBefore(it.store.state.value.currentPage)) }
        try {
            coroutineScope {
                launch { next.continueFrom(old, page) }
                if (nextSecond != null && oldSecond != null) launch { nextSecond.continueFrom(oldSecond, followOrBefore(oldSecond.store.state.value.currentPage)) }
            }
            tab.mutableState.update { it.copy(session = next, second = nextSecond) }
            val cleared = tab.editor.state.value.clearedHistory
            tab.assistant?.documentChanged(state.pageCount, forget = cleared != tab.seenClearedHistory, follow = ::follow)
            tab.seenClearedHistory = cleared
            narrator?.documentChanged(tab.spoken, ::follow)
        } finally {
            withContext(NonCancellable) {
                (if (tab.session === next) listOf(old, oldSecond) else listOf(next, nextSecond)).forEach { it?.close() }
            }
        }
    }

    private suspend fun remove(tab: DocumentTab) {
        val shown = state.value.sessionOf(tab)
        mutableState.update { state ->
            val index = state.tabs.indexOf(tab)
            if (index < 0) return@update state
            val tabs = state.tabs - tab
            val beside = state.pair?.sides?.find { it.tab !== tab }?.tab
            state.copy(
                tabs = tabs,
                active = if (state.active == tab) beside ?: tabs.getOrNull(index.coerceAtMost(tabs.lastIndex)) else state.active,
                sideBySide = state.sideBySide?.takeIf { tab !in it },
            )
        }
        // Null when it is already being closed.
        val watcher = watchers.remove(tab) ?: return
        if (narrator?.state?.value?.document === tab.spoken) narrator.close()
        organizers.close(tab)
        watcher.cancelAndJoin()
        // By now the changes are saved, or were given up.
        attempt(DRAFT_UNREADABLE) { drafts.discard(tab.origin.value.first) }
        savePlace(tab, shown)
        tab.state.value.second?.close()
        tab.session.close()
    }

    private suspend fun savePlace(tab: DocumentTab, session: ReaderSession = state.value.sessionOf(tab)) = attempt(PLACE_UNSAVED) {
        // A page number of an unsaved version can mean another page in the file on disk.
        if (tab.editor.state.value.file !== tab.savedFile) return@attempt
        val reader = session.store.state.value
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

        /** Where the document that comes with the app is said to be. It cannot be written to. */
        const val SAMPLE = "sample:welcome"

        /** How long a document may take until its tools are known. */
        const val READING = 15_000L

        /** Files that are not opened a second time just for a picture. */
        const val LARGE = 64 shl 20
        const val OTHER_VERSION = "changed since the draft"
        const val PLACE_UNSAVED = "Your reading position and settings could not be saved"
        const val CANNOT_OPEN = "Cannot open this file"
        const val CHOOSE_ANOTHER = "Choose another file"
        const val NOT_SAVED = "Not saved"
        const val DRAFT_UNREADABLE = "The backup of unsaved changes could not be used"
    }
}
