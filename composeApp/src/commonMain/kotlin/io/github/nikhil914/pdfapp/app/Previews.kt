package io.github.nikhil914.pdfapp.app

import androidx.compose.ui.graphics.ImageBitmap
import io.github.nikhil914.pdfapp.domain.ByteLruCache
import io.github.nikhil914.pdfapp.editing.DraftStorage
import io.github.nikhil914.pdfapp.editing.hash
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PixelRegion
import io.github.nikhil914.pdfapp.engine.RenderPriority
import io.github.nikhil914.pdfapp.reader.imageFromJpeg
import io.github.nikhil914.pdfapp.reader.toJpeg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Pictures of the first page of recent files, kept on this device as small files, one for each.
 * They only decorate, so whatever goes wrong with them is passed over in silence.
 */
class Previews(private val storage: DraftStorage) {
    private val lock = Mutex()
    private val memory = ByteLruCache<String, ImageBitmap>(MEMORY) { it.width.toLong() * it.height * 4 }
    private val mutableVersion = MutableStateFlow(0)

    /** Changes whenever a picture was added or removed. */
    val version: StateFlow<Int> = mutableVersion.asStateFlow()

    suspend fun find(location: String): ImageBitmap? = lock.withLock {
        memory[location] ?: quietly {
            val bytes = storage.read(nameOf(location)) ?: return@quietly null
            withContext(Dispatchers.Default) { imageFromJpeg(bytes) }?.also { memory[location] = it }
        }
    }

    /** Draws the top of the first page of [document] and keeps it for [location]. */
    suspend fun keep(location: String, document: PdfDocumentHandle) {
        val size = document.pageSizes.firstOrNull() ?: return
        quietly {
            val height = (WIDTH * size.height / size.width).roundToInt().coerceAtLeast(1)
            val region = PixelRegion(0, 0, WIDTH, height.coerceAtMost(WIDTH * 3 / 2))
            val raster = document.render(0, WIDTH, height, region, RenderPriority.Background)
            val bytes = withContext(Dispatchers.Default) { raster.toJpeg() }
            lock.withLock {
                storage.write(nameOf(location), bytes)
                memory.remove(location)
            }
            mutableVersion.update { it + 1 }
        }
    }

    suspend fun remove(location: String) {
        quietly {
            lock.withLock {
                memory.remove(location)
                storage.delete(nameOf(location))
            }
            mutableVersion.update { it + 1 }
        }
    }

    /** How many bytes the pictures take on this device. */
    suspend fun size(): Long = quietly { lock.withLock { storage.names().sumOf { storage.read(it)?.size?.toLong() ?: 0L } } } ?: 0L

    /** Drops every picture. A file gets a new one when it is opened next. */
    suspend fun clear() {
        quietly {
            lock.withLock {
                memory.clear()
                for (name in storage.names()) storage.delete(name)
            }
        }
        mutableVersion.update { it + 1 }
    }

    /** Drops the pictures of all other files. */
    suspend fun keepOnly(locations: Collection<String>) {
        val wanted = locations.mapTo(HashSet(), ::nameOf)
        quietly { lock.withLock { for (name in storage.names()) if (name !in wanted) storage.delete(name) } }
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun nameOf(location: String) = hash(location.encodeToByteArray()) + ".jpg"

    private companion object {
        const val WIDTH = 440
        const val MEMORY = 16L shl 20
    }
}
