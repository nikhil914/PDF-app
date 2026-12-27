package io.github.nikhil914.pdfapp.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import io.github.nikhil914.pdfapp.domain.ByteLruCache
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.TileKey
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PixelRegion
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.engine.RenderPriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

expect fun RasterImage.toImageBitmap(): ImageBitmap

/**
 * Bitmaps of one document within a fixed memory budget: a small preview of each page near the
 * viewport, and sharp tiles for what is on screen. Used from the UI thread only.
 */
class PageImages(
    private val document: PdfDocumentHandle,
    private val scope: CoroutineScope,
    private val budgetBytes: Long,
) {
    private val tiles = ByteLruCache<TileKey, ImageBitmap>(budgetBytes * 3 / 4, ::bytesOf)
    private val previews = ByteLruCache<Int, ImageBitmap>(budgetBytes / 4, ::bytesOf)
    private val tileJobs = HashMap<TileKey, Job>()
    private val previewJobs = HashMap<Int, Job>()
    private val failedPages = HashSet<Int>()

    /** Bitmaps that no longer match their page. They stay on screen until the new ones arrive. */
    private val staleTiles = HashSet<TileKey>()
    private val stalePreviews = HashSet<Int>()
    private var viewportTiles = emptyList<TileKey>()
    private var viewportPages = emptyList<Int>()
    private var thumbnailPages = emptyList<Int>()

    /** Changes when a bitmap arrives; read it while drawing to be redrawn. */
    var revision by mutableIntStateOf(0)
        private set

    val bytes: Long get() = tiles.bytes + previews.bytes

    fun tile(key: TileKey): ImageBitmap? = tiles[key]

    fun preview(page: Int): ImageBitmap? = previews[page]

    fun hasFailed(page: Int): Boolean = page in failedPages

    /** Loads what is missing and drops queued work that is no longer wanted. */
    fun show(wantedTiles: List<TileKey>, wantedPages: List<Int>) {
        keepOnly(tileJobs, wantedTiles.toSet())
        viewportTiles = wantedTiles
        viewportPages = wantedPages
        loadPreviews()
        for (key in wantedTiles) {
            if ((key in tiles && key !in staleTiles) || key in tileJobs || key.page in failedPages) continue
            tileJobs[key] = scope.launch {
                val region = PixelRegion(key.left, key.top, key.width, key.height)
                val image = draw(key.page, key.pageWidth, key.pageHeight, region, RenderPriority.Visible)
                tileJobs.remove(key)
                if (image != null) {
                    tiles[key] = image
                    staleTiles -= key
                    revision++
                }
            }
        }
    }

    /** Waits for the tiles asked for with [show]. */
    suspend fun awaitTiles() = tileJobs.values.toList().joinAll()

    /** Frees the sharp tiles of a document that is off screen; the small previews stay. */
    fun hide() {
        show(emptyList(), emptyList())
        tiles.clear()
        staleTiles.clear()
    }

    /** Draws [pages] again after what they show has changed. */
    fun refresh(pages: Set<Int>) {
        staleTiles += tiles.keysWhere { it.page in pages }
        stalePreviews += previews.keysWhere { it in pages }
        // Work under way may have started before the change.
        tileJobs.keys.filter { it.page in pages }.forEach { tileJobs.remove(it)?.cancel() }
        previewJobs.keys.filter { it in pages }.forEach { previewJobs.remove(it)?.cancel() }
        show(viewportTiles, viewportPages)
    }

    /** Splits the memory budget with other documents, so that [onScreen] of them together stay within it. */
    fun share(onScreen: Int) {
        // Previews keep theirs: a panel with small pages shows as many of them as before.
        tiles.maxBytes = budgetBytes / onScreen - previews.maxBytes
    }

    fun showThumbnails(pages: List<Int>) {
        thumbnailPages = pages
        loadPreviews()
    }

    private fun loadPreviews() {
        val wanted = viewportPages + thumbnailPages
        keepOnly(previewJobs, wanted.toSet())
        wanted.forEach(::loadPreview)
    }

    private fun loadPreview(page: Int) {
        if (page !in document.pageSizes.indices || (page in previews && page !in stalePreviews) || page in previewJobs || page in failedPages) return
        previewJobs[page] = scope.launch {
            val (width, height) = previewSize(document.pageSizes[page])
            val image = draw(page, width, height, PixelRegion(0, 0, width, height), RenderPriority.Preview)
            previewJobs.remove(page)
            if (image != null) {
                previews[page] = image
                stalePreviews -= page
                revision++
            }
        }
    }

    private suspend fun draw(page: Int, width: Int, height: Int, region: PixelRegion, priority: RenderPriority): ImageBitmap? =
        try {
            val raster = document.render(page, width, height, region, priority)
            withContext(Dispatchers.Default) { raster.toImageBitmap() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            failedPages += page
            revision++
            null
        }

    private fun <K> keepOnly(jobs: HashMap<K, Job>, wanted: Set<K>) {
        val stale = jobs.keys.filter { it !in wanted }
        for (key in stale) jobs.remove(key)?.cancel()
    }

    private fun previewSize(size: PdfPageSize): Pair<Int, Int> {
        val scale = PREVIEW_EDGE / maxOf(size.width, size.height)
        return (size.width * scale).roundToInt().coerceAtLeast(1) to (size.height * scale).roundToInt().coerceAtLeast(1)
    }

    private companion object {
        const val PREVIEW_EDGE = 640f

        fun bytesOf(image: ImageBitmap): Long = image.width.toLong() * image.height * 4
    }
}
