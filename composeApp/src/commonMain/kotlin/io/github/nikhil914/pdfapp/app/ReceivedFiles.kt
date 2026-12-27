package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.editing.DraftStorage
import io.github.nikhil914.pdfapp.editing.hash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Copies of files that other apps lent to this one only while it runs. With them such a file, and
 * unsaved changes to it, can still be opened after a restart.
 */
class ReceivedFiles(private val storage: DraftStorage) {
    private val lock = Mutex()

    suspend fun keep(location: String, file: PdfFile) {
        if (file.bytes.size > LARGEST) return
        quietly {
            storage.write(nameOf(location) + NAME, file.name.encodeToByteArray())
            storage.write(nameOf(location) + CONTENT, file.bytes)
        }
    }

    suspend fun find(location: String): PdfFile? = quietly {
        val name = storage.read(nameOf(location) + NAME) ?: return@quietly null
        storage.read(nameOf(location) + CONTENT)?.let { PdfFile(name.decodeToString(), it) }
    }

    /** Drops the copies of all other files. */
    suspend fun keepOnly(locations: Collection<String>) {
        val wanted = locations.mapTo(HashSet(), ::nameOf)
        quietly { for (name in storage.names()) if (name.substringBefore('.') !in wanted) storage.delete(name) }
    }

    /** Without a copy the file has to be opened from its own app again, which is no reason to fail now. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        lock.withLock { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun nameOf(location: String) = hash(location.encodeToByteArray())

    private companion object {
        const val NAME = ".name"
        const val CONTENT = ".pdf"
        const val LARGEST = 100 shl 20
    }
}
