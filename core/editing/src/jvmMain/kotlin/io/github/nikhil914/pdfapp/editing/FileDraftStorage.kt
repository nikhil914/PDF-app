package io.github.nikhil914.pdfapp.editing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

class FileDraftStorage(private val folder: File) : DraftStorage {
    override suspend fun names(): List<String> = withContext(Dispatchers.IO) { folder.list().orEmpty().toList() }

    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        folder.resolve(name).takeIf(File::isFile)?.readBytes()
    }

    override suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val temporary = File.createTempFile("draft", ".tmp", folder)
        try {
            FileOutputStream(temporary).use {
                it.write(bytes)
                // Without this the rename can reach the disk before the content does.
                it.fd.sync()
            }
            val target = folder.resolve(name).toPath()
            try {
                Files.move(temporary.toPath(), target, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target, REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
        Unit
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        folder.resolve(name).delete()
        Unit
    }
}
