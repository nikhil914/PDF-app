package io.github.nikhil914.pdfapp.assist

import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.PageShift
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.HiddenLine
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

sealed interface RecognitionState {
    data object Idle : RecognitionState

    /** Looking for pages without text, or waiting for another document. */
    data object Preparing : RecognitionState

    /** Goes on only after [TextRecognition.start] is told that the signatures may become invalid. */
    data object Signed : RecognitionState

    /** [done] of [total] pages are read. */
    data class Reading(val done: Int, val total: Int, val stopping: Boolean = false) : RecognitionState

    data object Writing : RecognitionState

    /** [message] is fit to show. */
    data class Finished(val message: String) : RecognitionState
}

/** What recognition of every document shares: the tools, and a queue, because reading needs all the memory and speed there is. */
class RecognitionTools(val ocr: OcrProvider, val engine: PdfEngine, val pages: PdfPageEditor) {
    internal val turn = Mutex()
}

/**
 * Makes the scanned pages of one open document searchable, as one undoable step. The document can be
 * read and edited meanwhile. [scope] must run on the thread of [editor].
 */
class TextRecognition(private val editor: DocumentEditor, private val tools: RecognitionTools, private val scope: CoroutineScope) {
    private class ReadPage(val geometry: PageGeometry, val lines: List<HiddenLine>)

    private val mutableState = MutableStateFlow<RecognitionState>(RecognitionState.Idle)
    private var job: Job? = null
    private var stopping = false

    val state: StateFlow<RecognitionState> = mutableState.asStateFlow()

    fun start(despiteSignatures: Boolean = false) {
        if (job?.isActive == true) return
        stopping = false
        mutableState.value = RecognitionState.Preparing
        job = scope.launch {
            mutableState.value = try {
                tools.turn.withLock { run(despiteSignatures) }
            } catch (failure: AssistException) {
                RecognitionState.Finished(failure.message.orEmpty())
            } catch (failure: PageEditException) {
                RecognitionState.Finished(failure.explanation)
            } catch (failure: PdfEditException) {
                RecognitionState.Finished(failure.message.orEmpty())
            } catch (_: PdfOpenException) {
                RecognitionState.Finished("The pages of this document could not be read.")
            }
        }
    }

    /** Ends after the page being read. What was read so far is kept. */
    fun stop() {
        when (val now = state.value) {
            is RecognitionState.Reading -> {
                stopping = true
                mutableState.value = now.copy(stopping = true)
            }
            RecognitionState.Preparing -> {
                job?.cancel()
                mutableState.value = RecognitionState.Idle
            }
            else -> Unit
        }
    }

    fun dismiss() {
        if (job?.isActive != true) mutableState.value = RecognitionState.Idle
    }

    private suspend fun run(despiteSignatures: Boolean): RecognitionState {
        editor.state.first { it.canEdit }
        val before = editor.state.value
        val file = editor.current()
        // Refusals should come now and not after minutes of reading.
        tools.pages.addHiddenText(file, emptyMap())
        if (!despiteSignatures && tools.pages.inspect(file).signed) return RecognitionState.Signed

        return coroutineScope {
            val shifts = ArrayList<PageShift?>()
            val following = launch {
                editor.state.map { it.file to it.shift }.distinctUntilChanged { old, new -> old.first === new.first }
                    .drop(1).collect { shifts += it.second }
            }
            try {
                var total = 0
                val read = withDocument(file) { document ->
                    val scanned = (0 until document.pageCount).filter { document.looksScanned(it) }
                    total = scanned.size
                    read(document, scanned)
                }
                if (total == 0) return@coroutineScope RecognitionState.Finished("Every page already has text.")
                val found = read.filterValues { it.lines.isNotEmpty() }
                if (found.isEmpty()) return@coroutineScope RecognitionState.Finished(report(0, read.size, total))
                if (editor.state.value.clearedHistory != before.clearedHistory) return@coroutineScope RecognitionState.Finished(REPLACED)

                mutableState.value = RecognitionState.Writing
                editor.state.first { it.canEdit }
                var written = 0
                editor.replace("Recognize text") { current ->
                    // The steps made until now have to arrive; no others can be made from here on.
                    yield()
                    if (editor.state.value.clearedHistory != before.clearedHistory) throw AssistException(REPLACED)
                    val places = found.entries.mapNotNull { (page, content) -> shifts.follow(page)?.let { it to content } }.toMap()
                    val fitting = withDocument(current) { document ->
                        places.filter { (page, content) -> page < document.pageCount && document.geometry(page) == content.geometry }
                    }
                    if (fitting.isEmpty()) throw AssistException(CHANGED)
                    written = fitting.size
                    DocumentFile(tools.pages.addHiddenText(current, fitting.mapValues { it.value.lines }), current.password)
                }
                RecognitionState.Finished(report(written, read.size, total, found.size - written))
            } finally {
                following.cancel()
            }
        }
    }

    private suspend fun read(document: PdfDocumentHandle, pages: List<Int>): Map<Int, ReadPage> {
        val read = LinkedHashMap<Int, ReadPage>()
        try {
            for (page in pages) {
                if (stopping) break
                mutableState.value = RecognitionState.Reading(read.size, pages.size)
                read[page] = ReadPage(document.geometry(page), tools.ocr.readPage(document, page))
            }
        } finally {
            tools.ocr.release()
        }
        return read
    }

    private fun List<PageShift?>.follow(page: Int): Int? =
        fold<PageShift?, Int?>(page) { at, shift -> if (at == null || shift == null) at else shift.follow(at) }

    private suspend fun <T> withDocument(file: DocumentFile, block: suspend (PdfDocumentHandle) -> T): T {
        val document = tools.engine.open(file.bytes, file.password)
        try {
            return block(document)
        } finally {
            withContext(NonCancellable) { document.close() }
        }
    }

    private fun report(written: Int, read: Int, total: Int, changed: Int = 0): String = buildList {
        add(if (written == 0) "No new text was found." else "Text recognized on ${pages(written)}. You can search and copy it now.")
        val empty = read - written - changed
        if (written > 0 && empty > 0) add("No text was found on ${pages(empty)}.")
        if (changed > 0) add("${pages(changed)} changed meanwhile and ${if (changed == 1) "was" else "were"} left out.")
        if (read < total) add("${pages(total - read)} still to do.")
    }.joinToString(" ")

    private fun pages(count: Int) = if (count == 1) "1 page" else "$count pages"

    private val PageEditException.explanation: String
        get() = when (reason) {
            PageEditException.Reason.NotAllowed -> "The author of this document does not allow changes to it."
            PageEditException.Reason.OldEncryption -> "This document uses an old kind of protection (RC4) that can be read but not changed."
            else -> "The text could not be added to this document."
        }

    private companion object {
        const val REPLACED = "The document was redacted or protected meanwhile, so the recognized text was dropped. Start again if you still need it."
        const val CHANGED = "The pages were changed meanwhile, so the recognized text no longer fits. Start again."
    }
}
