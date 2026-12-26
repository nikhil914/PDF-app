package io.github.nikhil914.pdfapp.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Replaces the file in one step, so a crash leaves either the old text or the new. */
class FileTextStorage(private val file: File) : TextStorage {
    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        try {
            if (file.exists()) file.readText() else null
        } catch (_: IOException) {
            null
        }
    }

    override suspend fun write(text: String) = withContext(Dispatchers.IO) {
        val folder = file.absoluteFile.parentFile
        folder.mkdirs()
        val temporary = File.createTempFile(file.name, ".tmp", folder)
        try {
            temporary.writeText(text)
            try {
                Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
        Unit
    }
}
