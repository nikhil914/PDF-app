package io.github.nikhil914.pdfapp.scan

import androidx.compose.ui.graphics.ImageBitmap
import io.github.nikhil914.pdfapp.domain.ByteLruCache
import io.github.nikhil914.pdfapp.domain.NewPage
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.editing.DraftStorage
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PdfPageEditor
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.reader.toImageBitmap
import io.github.nikhil914.pdfapp.reader.toJpeg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a scan needs from the app around it. */
interface ScanHost {
    /** Null where there is no camera to use. */
    val camera: PageCamera?

    /** Asks for photos; empty when cancelled. Problems with reading them have been reported already. */
    suspend fun pickPhotos(): List<ByteArray>

    /** Asks where to save the new document, saves it there and opens it. False when it was not saved. */
    suspend fun save(document: ByteArray): Boolean
}

sealed interface ScanWork {
    data object Adding : ScanWork

    /** Page [page] of [pages] is being made, counted from one. */
    data class Making(val page: Int, val pages: Int) : ScanWork

    data object Saving : ScanWork
}

enum class ScanProblem {
    /** No chosen file was a picture this device can read. */
    NoPicture,

    /** Some were, and those are in the scan now. */
    SomeLeftOut,

    /** A photo could not be kept or is gone. */
    Storage,

    /** The document could not be put together. */
    Document,
}

/** A page that was just deleted, and where it was. */
data class RemovedPage(val page: ScanPage, val position: Int)

data class ScanState(
    /** The scan is on screen, or would be if no document lay over it. */
    val open: Boolean = false,
    val pages: List<ScanPage> = emptyList(),
    /** The page that is shown large. */
    val shown: Long? = null,
    val work: ScanWork? = null,
    val problem: ScanProblem? = null,
    /** Said by the camera, in its own words. */
    val cameraProblem: String? = null,
    val removed: RemovedPage? = null,
)

/**
 * The one scan that can be under way. Its photos and settings are kept in [storage] until it is saved
 * or thrown away, so that it survives the app being stopped while the camera is open. [scope] must run
 * on the UI thread.
 */
class ScanStore(
    private val host: ScanHost,
    private val editor: PdfPageEditor,
    private val storage: DraftStorage,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(ScanState())
    // Filters come and go. A page whose filter is gone gets the usual one.
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private var nextId = 1L

    /** Full-size photos take tens of megabytes, so only one is in hand at a time. */
    private val drawing = Mutex()
    private val drawn = ByteLruCache<Drawn, ImageBitmap>(DRAWN_BYTES) { it.width.toLong() * it.height * 4 }

    /** Pages that are cut out but not filtered, so that trying one filter after the other is quick. Only used while [drawing]. */
    private val cut = ByteLruCache<Drawn, RasterImage>(CUT_BYTES) { it.rgba.size.toLong() }
    private val restored = scope.launch { restore() }

    val state: StateFlow<ScanState> = mutableState.asStateFlow()
    val hasCamera: Boolean get() = host.camera != null

    init {
        scope.launch {
            restored.join()
            state.map { it.pages }.distinctUntilChanged().drop(1).collectLatest { pages ->
                quietly { storage.write(INDEX, json.encodeToString(pages).encodeToByteArray()) }
            }
        }
    }

    /** Shows the scan that is under way, or begins one with the camera, or with photos where there is none. */
    fun start() {
        scope.launch {
            restored.join()
            if (state.value.pages.isNotEmpty() || hasCamera) mutableState.update { it.copy(open = true) }
            if (state.value.pages.isEmpty()) add { if (hasCamera) photograph(null) else choose() }
        }
    }

    fun addFromCamera() {
        scope.launch { add { photograph(null) } }
    }

    fun addPhotos() {
        scope.launch { add(::choose) }
    }

    /** Takes pages that arrive without having been asked for, because the app was restarted meanwhile. */
    fun receive(shots: suspend () -> List<Shot>) {
        scope.launch {
            restored.join()
            add(shots)
        }
    }

    /** Puts a new photo in the place of a page. */
    fun retake(id: Long) {
        scope.launch {
            val shot = ask { if (hasCamera) photograph(1) else choose() }.firstOrNull() ?: return@launch
            working(ScanWork.Adding) {
                val new = keep(shot)
                if (new == null) {
                    say(ScanProblem.NoPicture)
                } else {
                    val old = state.value.pages.find { it.id == id }
                    change(id) { new.copy(id = id).withLookOf(it) }
                    old?.let { quietly { storage.delete(it.photo) } }
                }
            }
        }
    }

    fun show(id: Long?) = mutableState.update { it.copy(shown = id) }

    fun setSheet(id: Long, sheet: Quad) = change(id) { it.copy(sheet = sheet) }

    fun turn(id: Long) = change(id) { it.copy(quarterTurns = (it.quarterTurns + 1).mod(4)) }

    fun setFilter(id: Long, filter: ScanFilter) = change(id) { it.copy(filter = filter) }

    /** Both run from -1 to 1, and 0 leaves the page as its filter made it. */
    fun setAdjustment(id: Long, brightness: Float, contrast: Float) =
        change(id) { it.copy(brightness = brightness.coerceIn(-1f, 1f), contrast = contrast.coerceIn(-1f, 1f)) }

    /** Gives every page the filter, brightness and contrast of this one. */
    fun useOnAllPages(id: Long) = mutableState.update { state ->
        val model = state.pages.find { it.id == id } ?: return@update state
        state.copy(pages = state.pages.map { it.withLookOf(model) })
    }

    /** Moves a page so that it ends up at [position]. */
    fun move(id: Long, position: Int) = mutableState.update { state ->
        val page = state.pages.find { it.id == id } ?: return@update state
        val others = state.pages - page
        val target = position.coerceIn(0, others.size)
        state.copy(pages = others.take(target) + page + others.drop(target))
    }

    /** Until [settleRemoval], [undoRemoval] brings the page back. */
    fun delete(id: Long) {
        settleRemoval()
        mutableState.update { state ->
            val position = state.pages.indexOfFirst { it.id == id }
            if (position < 0) return@update state
            val page = state.pages[position]
            state.copy(pages = state.pages - page, shown = state.shown.takeIf { it != id }, removed = RemovedPage(page, position))
        }
    }

    fun undoRemoval() = mutableState.update { state ->
        val removed = state.removed ?: return@update state
        val position = removed.position.coerceAtMost(state.pages.size)
        state.copy(pages = state.pages.take(position) + removed.page + state.pages.drop(position), removed = null)
    }

    fun settleRemoval() {
        val removed = state.value.removed ?: return
        mutableState.update { it.copy(removed = null) }
        scope.launch { quietly { storage.delete(removed.page.photo) } }
    }

    fun dismissProblem() = mutableState.update { it.copy(problem = null, cameraProblem = null) }

    /** Throws the scan away with all its photos. */
    fun discard() {
        scope.launch { clear() }
    }

    /** Makes the document and hands it to the app. The scan stays when it is not saved. */
    fun save() {
        val pages = state.value.pages
        if (pages.isEmpty()) return
        scope.launch {
            working(ScanWork.Making(1, pages.size)) {
                val document = try {
                    make(pages)
                } catch (_: PageEditException) {
                    return@working say(ScanProblem.Document)
                } ?: return@working say(ScanProblem.Storage)
                mutableState.update { it.copy(work = ScanWork.Saving) }
                if (host.save(document)) clear()
            }
        }
    }

    /**
     * The page as it will be in the document, but before its brightness and contrast, and with neither
     * side longer than [maxSide]. Null when its photo cannot be read.
     */
    suspend fun picture(page: ScanPage, maxSide: Int): ImageBitmap? = draw(Drawn(page.unadjusted.copy(id = 0, finished = false), maxSide))

    /** What there is of [picture] already, in the best size. */
    internal fun readyPicture(page: ScanPage): ImageBitmap? {
        val wanted = page.unadjusted.copy(id = 0, finished = false)
        return drawn.keysWhere { it.page == wanted }.maxByOrNull { it.maxSide }?.let { drawn[it] }
    }

    /** The photo a page is cut from, all of it and in its own colours. */
    suspend fun photo(page: ScanPage, maxSide: Int): ImageBitmap? =
        picture(page.copy(sheet = Quad.Whole, quarterTurns = 0, filter = ScanFilter.Original), maxSide)

    private data class Drawn(val page: ScanPage, val maxSide: Int)

    private suspend fun draw(wanted: Drawn): ImageBitmap? {
        drawn[wanted]?.let { return it }
        val image = quietly {
            drawing.withLock {
                // Print is lost in a small picture before a filter can bring it out, so that comes first.
                val key = Drawn(wanted.page.copy(filter = ScanFilter.Original), max(wanted.maxSide, FILTER_SIDE))
                val base = cut[key] ?: run {
                    val bytes = storage.read(wanted.page.photo) ?: return@quietly null
                    withContext(Dispatchers.Default) { decodePhoto(bytes, key.maxSide)?.cut(wanted.page) } ?: return@quietly null
                }.also { cut[key] = it }
                withContext(Dispatchers.Default) { base.filtered(wanted.page.filter).shrunk(wanted.maxSide).toImageBitmap() }
            }
        }
        if (image != null) drawn[wanted] = image
        return image
    }

    private suspend fun photograph(limit: Int?): List<Shot> = host.camera?.photograph(limit).orEmpty()

    private suspend fun choose(): List<Shot> = host.pickPhotos().map { Shot(it) }

    private suspend fun ask(from: suspend () -> List<Shot>): List<Shot> = try {
        from()
    } catch (failure: CameraException) {
        mutableState.update { it.copy(cameraProblem = failure.message) }
        emptyList()
    }

    private suspend fun add(from: suspend () -> List<Shot>) {
        val shots = ask(from)
        if (shots.isEmpty()) return
        mutableState.update { it.copy(open = true) }
        working(ScanWork.Adding) {
            var unread = 0
            for (shot in shots) {
                val page = keep(shot)
                if (page == null) unread++ else mutableState.update { it.copy(pages = it.pages + page) }
            }
            if (unread == shots.size) say(ScanProblem.NoPicture) else if (unread > 0) say(ScanProblem.SomeLeftOut)
        }
    }

    /** Stores a photo and looks for the sheet on it. Null when it is not a picture. */
    private suspend fun keep(shot: Shot): ScanPage? {
        val small = withContext(Dispatchers.Default) { decodePhoto(shot.bytes, SEARCH_SIDE) } ?: return null
        val id = nextId++
        val name = "$PHOTO$id"
        storage.write(name, shot.bytes)
        if (shot.finished) return ScanPage(id, name, finished = true)
        return ScanPage(id, name, withContext(Dispatchers.Default) { small.findSheet() })
    }

    private suspend fun make(pages: List<ScanPage>): ByteArray? {
        val pictures = HashMap<SourceId, DocumentFile>()
        val planned = pages.mapIndexed { index, page ->
            mutableState.update { it.copy(work = ScanWork.Making(index + 1, pages.size)) }
            val photo = storage.read(page.photo) ?: return null
            val picture = drawing.withLock {
                withContext(Dispatchers.Default) { if (page.isAsScanned) photo else decodePhoto(photo, FULL_SIDE)?.finish(page)?.toJpeg() }
            } ?: return null
            val pixels = editor.imageSize(picture) ?: return null
            val source = SourceId(index + 1)
            pictures[source] = DocumentFile(picture)
            NewPage(PageOrigin.Picture(source), paperSize(pixels))
        }
        return editor.arrange(null, PagePlan.Empty.insert(0, planned), pictures)
    }

    private fun RasterImage.cut(page: ScanPage) = straighten(page.sheet, page.quarterTurns)

    private fun RasterImage.finish(page: ScanPage) = cut(page).filtered(page.filter).adjusted(page.brightness, page.contrast)

    private fun change(id: Long, edit: (ScanPage) -> ScanPage) =
        mutableState.update { state -> state.copy(pages = state.pages.map { if (it.id == id) edit(it) else it }) }

    private fun say(problem: ScanProblem) = mutableState.update { it.copy(problem = problem) }

    private suspend fun working(work: ScanWork, block: suspend () -> Unit) {
        mutableState.update { it.copy(work = work) }
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Each platform has its own exceptions for a full disk.
            say(ScanProblem.Storage)
        } finally {
            mutableState.update { it.copy(work = null) }
        }
    }

    private suspend fun clear() {
        mutableState.value = ScanState(work = state.value.work)
        drawn.clear()
        drawing.withLock { cut.clear() }
        quietly { storage.names().forEach { storage.delete(it) } }
    }

    private suspend fun restore() {
        quietly {
            val index = storage.read(INDEX)
            val names = storage.names()
            val pages = try {
                index?.let { json.decodeFromString<List<ScanPage>>(it.decodeToString()) }.orEmpty()
            } catch (_: SerializationException) {
                emptyList()
            }.filter { it.photo in names }
            // Photos of pages that were deleted just before the app stopped.
            for (name in names) if (name != INDEX && pages.none { it.photo == name }) storage.delete(name)
            nextId = (pages.maxOfOrNull { max(it.id, it.photo.removePrefix(PHOTO).toLongOrNull() ?: 0) } ?: 0) + 1
            mutableState.update { it.copy(open = pages.isNotEmpty(), pages = pages) }
        }
    }

    /** For what the scan can do without. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val INDEX = "scan.json"
        const val PHOTO = "photo-"

        /** Enough to find a sheet, and quick on a phone. */
        const val SEARCH_SIDE = 256

        /** Some 240 dots per inch on A4, which reads well and prints well. */
        const val FULL_SIDE = 2800

        /** Filters need to see the print, which takes some 100 dots per inch. */
        const val FILTER_SIDE = 1200
        const val DRAWN_BYTES = 48L shl 20
        const val CUT_BYTES = 24L shl 20
    }
}

/** Keeps the shape of the picture and makes its long side that of A4, or the page exactly A4 or Letter when it has that shape. */
internal fun paperSize(pixels: PdfPageSize): PdfPageSize {
    val long = max(pixels.width, pixels.height)
    val short = min(pixels.width, pixels.height)
    val (paperShort, paperLong) = when {
        abs(long / short / PAPER[0] - 1) < SAME_SHAPE -> A4_SHORT to A4_LONG
        abs(long / short / PAPER[1] - 1) < SAME_SHAPE -> 612f to 792f
        else -> A4_LONG * short / long to A4_LONG
    }
    return if (pixels.width > pixels.height) PdfPageSize(paperLong, paperShort) else PdfPageSize(paperShort, paperLong)
}

private const val SAME_SHAPE = 0.01f
private const val A4_SHORT = 595f
private const val A4_LONG = 842f
