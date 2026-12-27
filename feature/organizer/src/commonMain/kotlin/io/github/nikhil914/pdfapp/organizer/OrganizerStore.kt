package io.github.nikhil914.pdfapp.organizer

import io.github.nikhil914.pdfapp.domain.CommandStack
import io.github.nikhil914.pdfapp.domain.NewPage
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PageSplit
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PlanChange
import io.github.nikhil914.pdfapp.domain.PlannedPage
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.SplitPart
import io.github.nikhil914.pdfapp.engine.Compression
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.EditInfo
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.organizer.resources.Res
import io.github.nikhil914.pdfapp.organizer.resources.busy_adding
import io.github.nikhil914.pdfapp.organizer.resources.busy_document
import io.github.nikhil914.pdfapp.organizer.resources.busy_extracting
import io.github.nikhil914.pdfapp.organizer.resources.busy_picture
import io.github.nikhil914.pdfapp.organizer.resources.busy_saving
import io.github.nikhil914.pdfapp.organizer.resources.busy_splitting
import io.github.nikhil914.pdfapp.organizer.resources.compressed_little
import io.github.nikhil914.pdfapp.organizer.resources.compressed_nothing
import io.github.nikhil914.pdfapp.organizer.resources.compressed_text
import io.github.nikhil914.pdfapp.organizer.resources.compressed_title
import io.github.nikhil914.pdfapp.organizer.resources.edit_damaged
import io.github.nikhil914.pdfapp.organizer.resources.edit_missing_characters
import io.github.nikhil914.pdfapp.organizer.resources.edit_not_allowed
import io.github.nikhil914.pdfapp.organizer.resources.edit_old_encryption
import io.github.nikhil914.pdfapp.organizer.resources.edit_password
import io.github.nikhil914.pdfapp.organizer.resources.edit_unknown_image
import io.github.nikhil914.pdfapp.organizer.resources.extracted_name
import io.github.nikhil914.pdfapp.organizer.resources.extracted_text
import io.github.nikhil914.pdfapp.organizer.resources.extracted_title
import io.github.nikhil914.pdfapp.organizer.resources.last_page
import io.github.nikhil914.pdfapp.organizer.resources.no_pages
import io.github.nikhil914.pdfapp.organizer.resources.not_a_pdf
import io.github.nikhil914.pdfapp.organizer.resources.not_a_picture
import io.github.nikhil914.pdfapp.organizer.resources.split_done
import io.github.nikhil914.pdfapp.organizer.resources.split_text
import io.github.nikhil914.pdfapp.organizer.resources.step_compress
import io.github.nikhil914.pdfapp.organizer.resources.step_organize
import io.github.nikhil914.pdfapp.organizer.resources.step_remove
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

class OrganizerFile(val name: String, val bytes: ByteArray)

enum class FileKind { Pdf, Image }

/** What the organizer needs from the app around it. */
interface OrganizerHost {
    /** The open document with every change made so far. */
    suspend fun current(): DocumentFile

    /** Replaces the open document as one step that the app can undo. [pages] is null when they stay in place. */
    suspend fun replace(label: String, pages: PageMap?, change: suspend (DocumentFile) -> ByteArray)

    /** Files the user chose, or none. */
    suspend fun pick(kind: FileKind): List<OrganizerFile>

    /** Writes new files where the user says. False when the user changed their mind. */
    suspend fun export(files: List<OrganizerFile>): Boolean

    /** Today's date as the user writes it. */
    fun today(): String
}

class ChosenPicture(val bytes: ByteArray, val pixels: PdfPageSize)

data class PasswordPrompt(val fileName: String, val wrong: Boolean)

data class OrganizerState(
    val history: CommandStack<PagePlan>,
    val selection: Set<Long> = emptySet(),
    /** Files the pages are drawn from. */
    val sources: Map<SourceId, PdfDocumentHandle> = emptyMap(),
    val info: EditInfo? = null,
    val marks: List<PlacedMark> = emptyList(),
    /** What is being done now, empty until its name is known. Input waits until this is null. */
    val busy: String? = null,
    val password: PasswordPrompt? = null,
    val message: String? = null,
    /** The headline of [message] when it tells of something that went well. */
    val success: String? = null,
    /** The document was replaced or written, and the organizer has nothing more to do. */
    val finished: Boolean = false,
) {
    val plan: PagePlan get() = history.state
    /** There are page changes that [OrganizerStore.apply] has yet to write. */
    val isChanged: Boolean get() = history.canUndo
    val selectedPages: List<PlannedPage> get() = plan.pages.filter { it.id in selection }

    /** The selected positions, or all when nothing is selected. */
    val targets: Set<Int>
        get() = plan.pages.indices.filterTo(LinkedHashSet()) { selection.isEmpty() || plan.pages[it].id in selection }
}

/**
 * The organizer of one document, or of a new file when [document] is null. Nothing changes in the
 * document until [apply]. [scope] must run on a single thread.
 */
class OrganizerStore(
    private val document: PdfDocumentHandle?,
    val fileName: String,
    private val engine: PdfEngine,
    private val editor: PdfPageEditor,
    private val host: OrganizerHost,
    private val scope: CoroutineScope,
) {
    private val original = PagePlan.of(document?.pageSizes.orEmpty())
    private val mutableState = MutableStateFlow(
        OrganizerState(CommandStack(original), sources = document?.let { mapOf(SourceId.Open to it) }.orEmpty()),
    )
    private val files = HashMap<SourceId, DocumentFile>()
    private var nextSource = 1
    private var anchor: Long? = null
    private var passwordAnswer: CompletableDeferred<String?>? = null
    private var work: Job? = null

    val state: StateFlow<OrganizerState> = mutableState.asStateFlow()
    val isNewFile: Boolean get() = document == null

    init {
        if (document != null) {
            run(Res.string.busy_document) {
                val source = host.current()
                val info = editor.inspect(source)
                val marks = editor.marks(source)
                mutableState.update { it.copy(info = info, marks = marks) }
            }
        }
    }

    fun toggle(id: Long) {
        anchor = id
        mutableState.update { it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id) }
    }

    /** Selects everything between the page selected last and [id]. */
    fun selectTo(id: Long) {
        val pages = state.value.plan.pages
        val from = pages.indexOfFirst { it.id == anchor }
        val to = pages.indexOfFirst { it.id == id }
        if (from < 0 || to < 0) return toggle(id)
        val range = pages.subList(minOf(from, to), maxOf(from, to) + 1).map { it.id }
        mutableState.update { it.copy(selection = it.selection + range) }
    }

    fun selectAll() = mutableState.update { state -> state.copy(selection = state.plan.pages.mapTo(HashSet()) { it.id }) }

    fun clearSelection() = mutableState.update { it.copy(selection = emptySet()) }

    fun undo() = travel { it.undo() }

    fun redo() = travel { it.redo() }

    fun move(ids: Set<Long>, target: Int) = change("Move pages") { it.move(ids, target) }

    fun rotate(quarterTurns: Int) = change("Rotate pages") { it.rotate(state.value.selection, quarterTurns) }

    fun duplicate() = change("Duplicate pages") { it.duplicate(state.value.selection) }

    fun crop(margins: PageMargins) = change("Crop pages") { it.crop(state.value.selection, margins) }

    fun delete() {
        val left = state.value.plan.delete(state.value.selection)
        if (left.size == 0 && !isNewFile) return tell(Res.string.last_page)
        change("Delete pages") { left }
    }

    fun insertBlank(pattern: PagePattern) {
        val pages = state.value.plan.pages
        val size = pages.getOrNull(insertPosition() - 1)?.displaySize ?: A4
        insert("Insert page", listOf(NewPage(PageOrigin.Blank(pattern), size)))
    }

    fun insertFiles(kind: FileKind) = run(Res.string.busy_adding) {
        val added = ArrayList<NewPage>()
        for (file in host.pick(kind)) added += if (kind == FileKind.Pdf) addPdf(file) else addPicture(file)
        if (added.isNotEmpty()) insert(if (kind == FileKind.Pdf) "Insert pages" else "Insert images", added)
    }

    fun answerPassword(password: String?) {
        passwordAnswer?.complete(password)
    }

    /**
     * Writes any page changes into the document now, before it is saved or closed. False when that
     * failed and the changes are still here.
     */
    suspend fun commit(): Boolean {
        work?.join()
        if (isNewFile || state.value.finished || !state.value.isChanged) return true
        apply()
        work?.join()
        return state.value.finished
    }

    /** Writes the planned pages into the document, or into a new file. */
    fun apply() = run(Res.string.busy_saving) {
        val plan = state.value.plan
        when {
            plan.size == 0 -> say(getString(Res.string.no_pages))
            isNewFile -> {
                val bytes = editor.arrange(null, plan, files)
                if (host.export(listOf(OrganizerFile("$fileName.pdf", bytes)))) finish()
            }
            else -> {
                if (plan != original) host.replace(getString(Res.string.step_organize), plan.toPageMap()) { editor.arrange(it, plan, files) }
                finish()
            }
        }
    }

    fun extract() = run(Res.string.busy_extracting) {
        val chosen = state.value.plan.keepOnly(state.value.selection)
        val bytes = editor.arrange(baseSource(), chosen, files)
        if (host.export(listOf(OrganizerFile(getString(Res.string.extracted_name, fileName) + ".pdf", bytes)))) say(getString(Res.string.extracted_text), getString(Res.string.extracted_title))
    }

    fun split(parts: List<SplitPart>) = run(Res.string.busy_splitting) {
        val plan = state.value.plan
        val base = baseSource()
        val names = PageSplit.fileNames(fileName, parts)
        val written = parts.mapIndexed { index, part ->
            val ids = part.pages.mapTo(HashSet()) { plan.pages[it].id }
            OrganizerFile(names[index], editor.arrange(base, plan.keepOnly(ids), files))
        }
        if (host.export(written)) say(getPluralString(Res.plurals.split_text, written.size, written.size), getString(Res.string.split_done))
    }

    /** Adds [mark] to the selected pages, or to all, after any page changes. */
    fun addMark(label: String, mark: PageMark) {
        val targets = state.value.targets
        replaceDocument({ label }) { editor.addMark(it, targets, mark) }
    }

    /** Puts [mark] where [old] is now, wherever its pages have moved. */
    fun changeMark(label: String, old: PlacedMark, mark: PageMark) = replaceDocument({ label }) { source ->
        val pages = editor.marks(source).find { it.id == old.id }?.pages.orEmpty().toSet()
        if (pages.isEmpty()) {
            source.bytes
        } else {
            editor.addMark(DocumentFile(editor.removeMarks(source, setOf(old.id)), source.password), pages, mark)
        }
    }

    fun removeMark(mark: PlacedMark) = replaceDocument({ getString(Res.string.step_remove) }) { editor.removeMarks(it, setOf(mark.id)) }

    fun compress(level: Compression) = replaceDocument({ getString(Res.string.step_compress) }) { source ->
        editor.compress(source, level).also { small ->
            val saved = source.bytes.size - small.size
            if (saved > 0) {
                val percent = (saved * 100L / source.bytes.size).toInt()
                say(
                    getString(Res.string.compressed_text, readableSize(source.bytes.size), readableSize(small.size)),
                    if (percent > 0) getString(Res.string.compressed_title, percent) else getString(Res.string.compressed_little),
                )
            } else {
                say(getString(Res.string.compressed_nothing))
            }
        }
    }

    /** Page [position] of the plan as a file of its own, for trying marks on. [without] is left out. */
    suspend fun singlePage(position: Int, without: PlacedMark? = null): DocumentFile {
        val plan = state.value.plan
        val base = baseSource()
        val page = DocumentFile(editor.arrange(base, plan.keepOnly(setOf(plan.pages[position].id)), files), base?.password)
        return if (without == null) page else DocumentFile(editor.removeMarks(page, setOf(without.id)), page.password)
    }

    /** Draws a file made by [singlePage] with [mark] on it, [longEdge] pixels long. */
    suspend fun preview(page: DocumentFile, mark: PageMark?, longEdge: Int): RasterImage {
        val shown = engine.open(if (mark == null) page.bytes else editor.addMark(page, setOf(0), mark), page.password)
        try {
            val size = shown.pageSizes.single()
            val scale = longEdge / maxOf(size.width, size.height)
            return shown.render(
                page = 0,
                pageWidth = (size.width * scale).roundToInt().coerceAtLeast(1),
                pageHeight = (size.height * scale).roundToInt().coerceAtLeast(1),
            )
        } finally {
            withContext(NonCancellable) { shown.close() }
        }
    }

    /** Lets the user choose a picture and hands it over with its size in pixels. */
    fun pickPicture(onPicked: (ChosenPicture) -> Unit) = run(Res.string.busy_picture) {
        val file = host.pick(FileKind.Image).firstOrNull() ?: return@run
        val size = editor.imageSize(file.bytes)
        if (size == null) say(getString(Res.string.not_a_picture, file.name)) else onPicked(ChosenPicture(file.bytes, size))
    }

    /** One part for each chapter, at the places the chapters have in the plan. */
    fun chapters(): List<SplitPart> {
        val state = state.value
        val places = state.plan.toPageMap()
        val outline = state.info?.outline.orEmpty().mapNotNull { node ->
            node.page?.let(places::currentIndexOf)?.let { node.copy(page = it) }
        }
        return PageSplit.byChapters(outline, state.plan.size)
    }

    /** Where [mark] shows first in the plan; null when its pages were deleted. */
    fun positionOf(mark: PlacedMark): Int? {
        val places = state.value.plan.toPageMap()
        return mark.pages.firstNotNullOfOrNull(places::currentIndexOf)
    }

    fun today(): String = host.today()

    fun dismissMessage() = mutableState.update { it.copy(message = null, success = null) }

    /** Stops all work and closes the files that were added. */
    suspend fun close() {
        passwordAnswer?.complete(null)
        work?.cancelAndJoin()
        val added = state.value.sources - SourceId.Open
        withContext(NonCancellable) { added.values.forEach { it.close() } }
    }

    private suspend fun baseSource(): DocumentFile? = if (isNewFile) null else host.current()

    private fun replaceDocument(label: suspend () -> String, edit: suspend (DocumentFile) -> ByteArray) = run(label) {
        val plan = state.value.plan
        val arranged = plan != original
        host.replace(label(), if (arranged) plan.toPageMap() else null) { source ->
            edit(if (arranged) DocumentFile(editor.arrange(source, plan, files), source.password) else source)
        }
        finish()
    }

    private fun insertPosition(): Int {
        val state = state.value
        return state.plan.pages.indexOfLast { it.id in state.selection }.takeIf { it >= 0 }?.plus(1) ?: state.plan.size
    }

    private fun insert(label: String, pages: List<NewPage>) {
        val known = state.value.plan.pages.mapTo(HashSet()) { it.id }
        val position = insertPosition()
        change(label) { it.insert(position, pages) }
        mutableState.update { state -> state.copy(selection = state.plan.pages.map { it.id }.filterTo(HashSet()) { it !in known }) }
    }

    private suspend fun addPdf(file: OrganizerFile): List<NewPage> {
        var password: String? = null
        while (true) {
            try {
                val handle = engine.open(file.bytes, password)
                val source = keep(handle, DocumentFile(file.bytes, password))
                return handle.pageSizes.mapIndexed { index, size -> NewPage(PageOrigin.FromFile(source, index), size) }
            } catch (failure: PdfOpenException) {
                when (failure.reason) {
                    PdfOpenException.Reason.PasswordRequired, PdfOpenException.Reason.WrongPassword ->
                        password = askPassword(PasswordPrompt(file.name, wrong = password != null)) ?: return emptyList()
                    else -> {
                        say(getString(Res.string.not_a_pdf, file.name))
                        return emptyList()
                    }
                }
            }
        }
    }

    private suspend fun addPicture(file: OrganizerFile): List<NewPage> {
        val pixels = editor.imageSize(file.bytes)
        if (pixels == null) {
            say(getString(Res.string.not_a_picture, file.name))
            return emptyList()
        }
        val size = if (pixels.width > pixels.height) PdfPageSize(A4.height, A4.width) else A4
        val source = SourceId(nextSource)
        val page = NewPage(PageOrigin.Picture(source), size)
        val picture = DocumentFile(file.bytes)
        val drawn = editor.arrange(null, PagePlan.Empty.insert(0, listOf(page)), mapOf(source to picture))
        keep(engine.open(drawn), picture)
        return listOf(page)
    }

    private fun keep(handle: PdfDocumentHandle, source: DocumentFile): SourceId {
        val id = SourceId(nextSource++)
        files[id] = source
        mutableState.update { it.copy(sources = it.sources + (id to handle)) }
        return id
    }

    private suspend fun askPassword(prompt: PasswordPrompt): String? {
        val answer = CompletableDeferred<String?>()
        passwordAnswer = answer
        mutableState.update { it.copy(password = prompt) }
        return try {
            answer.await()
        } finally {
            passwordAnswer = null
            mutableState.update { it.copy(password = null) }
        }
    }

    private fun change(label: String, edit: (PagePlan) -> PagePlan) = mutableState.update { state ->
        val next = edit(state.plan)
        if (next == state.plan) return@update state
        val ids = next.pages.mapTo(HashSet()) { it.id }
        state.copy(history = state.history.execute(PlanChange(label, state.plan, next)), selection = state.selection intersect ids)
    }

    private fun travel(step: (CommandStack<PagePlan>) -> CommandStack<PagePlan>) = mutableState.update { state ->
        val history = step(state.history)
        val ids = history.state.pages.mapTo(HashSet()) { it.id }
        state.copy(history = history, selection = state.selection intersect ids)
    }

    private fun say(message: String, success: String? = null) = mutableState.update { it.copy(message = message, success = success) }

    private fun tell(message: StringResource) {
        scope.launch { say(getString(message)) }
    }

    private fun finish() = mutableState.update { it.copy(finished = true) }

    private fun run(label: StringResource, block: suspend () -> Unit) = run({ getString(label) }, block)

    /** One thing at a time: a request made while another runs is ignored. */
    private fun run(label: suspend () -> String, block: suspend () -> Unit) {
        if (state.value.busy != null) return
        mutableState.update { it.copy(busy = "") }
        work = scope.launch {
            try {
                val name = label()
                mutableState.update { it.copy(busy = name) }
                block()
            } catch (failure: PageEditException) {
                say(failure.explain())
            } catch (failure: PdfEditException) {
                say(failure.message.orEmpty())
            } finally {
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    companion object {
        val A4 = PdfPageSize(595f, 842f)
    }
}

internal fun readableSize(bytes: Int): String = when {
    bytes >= 1 shl 20 -> "${(bytes * 10L / (1 shl 20)).let { "${it / 10}.${it % 10}" }} MB"
    else -> "${(bytes + 1023) / 1024} KB"
}

internal suspend fun PageEditException.explain(): String = when (reason) {
    PageEditException.Reason.WrongPassword -> getString(Res.string.edit_password)
    PageEditException.Reason.Damaged -> getString(Res.string.edit_damaged)
    PageEditException.Reason.OldEncryption -> getString(Res.string.edit_old_encryption)
    PageEditException.Reason.NotAllowed -> getString(Res.string.edit_not_allowed)
    PageEditException.Reason.UnknownImage -> getString(Res.string.edit_unknown_image)
    PageEditException.Reason.MissingCharacters -> getString(Res.string.edit_missing_characters, detail.orEmpty())
}
