package io.github.nikhil914.pdfapp.android

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import io.github.nikhil914.pdfapp.app.FileAccessException
import io.github.nikhil914.pdfapp.app.Files
import io.github.nikhil914.pdfapp.app.PdfFile
import io.github.nikhil914.pdfapp.app.ReceivedFiles
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.file_access_ended
import io.github.nikhil914.pdfapp.app.resources.file_moved
import io.github.nikhil914.pdfapp.app.resources.file_not_created
import io.github.nikhil914.pdfapp.app.resources.file_read_only
import io.github.nikhil914.pdfapp.app.resources.file_save_incomplete
import io.github.nikhil914.pdfapp.app.resources.file_too_large_for_device
import io.github.nikhil914.pdfapp.app.resources.file_unreadable
import io.github.nikhil914.pdfapp.security.ui.FileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class ContentFiles(
    private val resolver: ContentResolver,
    private val dialogs: SystemDialogs,
    private val received: ReceivedFiles,
) : Files {
    /** Open to this app only while it runs. */
    private val lent = ConcurrentHashMap.newKeySet<String>()

    override suspend fun read(location: String): PdfFile = try {
        load(location).also { if (location in lent) received.keep(location, it) }
    } catch (failure: FileAccessException) {
        received.find(location) ?: throw failure
    }

    override suspend fun keepOnly(locations: Collection<String>) = received.keepOnly(locations)

    private suspend fun load(location: String): PdfFile = withContext(Dispatchers.IO) {
        val uri = Uri.parse(location)
        try {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw FileAccessException(getString(Res.string.file_unreadable))
            PdfFile(name(location), bytes)
        } catch (failure: SecurityException) {
            throw FileAccessException(getString(Res.string.file_access_ended), failure)
        } catch (failure: IOException) {
            throw FileAccessException(getString(Res.string.file_moved), failure)
        } catch (failure: OutOfMemoryError) {
            throw FileAccessException(getString(Res.string.file_too_large_for_device), failure)
        }
    }

    override suspend fun write(location: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        try {
            val stream = resolver.openOutputStream(Uri.parse(location), "wt") ?: throw IOException("no stream")
            stream.use { it.write(bytes) }
            if (location in lent) received.keep(location, PdfFile(name(location), bytes))
        } catch (failure: SecurityException) {
            throw FileAccessException(getString(Res.string.file_read_only), failure)
        } catch (failure: IOException) {
            // Android has no way to replace a shared file in one step.
            throw FileAccessException(getString(Res.string.file_save_incomplete), failure)
        } catch (failure: UnsupportedOperationException) {
            throw FileAccessException(getString(Res.string.file_read_only), failure)
        }
    }

    override suspend fun version(location: String): String? = withContext(Dispatchers.IO) {
        query(Uri.parse(location), DocumentsContract.Document.COLUMN_LAST_MODIFIED)
    }

    override suspend fun name(location: String): String = withContext(Dispatchers.IO) {
        val uri = Uri.parse(location)
        query(uri, OpenableColumns.DISPLAY_NAME) ?: uri.lastPathSegment ?: "Document.pdf"
    }

    /** Providers may leave out columns or refuse the question altogether. */
    private fun query(uri: Uri, column: String): String? = try {
        resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(column)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getString(index) else null
        }
    } catch (_: RuntimeException) {
        // Which one depends on the provider: the media list of older phones fails with an SQLiteException for a column it lacks.
        null
    }

    override suspend fun pickDocuments(): List<String> = dialogs.openDocuments().onEach(::keepAccess).map(Uri::toString)

    override suspend fun pick(kind: FileKind): ByteArray? {
        // File managers rarely know the type of a certificate.
        val uri = dialogs.openFile(if (kind == FileKind.Picture) "image/*" else "*/*") ?: return null
        return try {
            load(uri.toString()).bytes
        } catch (_: FileAccessException) {
            // Reported by whoever asked, as a file of the wrong kind.
            ByteArray(0)
        }
    }

    /** Providers rarely know the type of these files, so any may be chosen. */
    override suspend fun pickOther(endings: List<String>): String? = dialogs.openOther()?.toString()

    override suspend fun pickPictures(): List<String> = dialogs.openPictures().map(Uri::toString)

    override suspend fun pickSave(name: String): String? = dialogs.createDocument(name)?.also(::keepAccess)?.toString()

    override suspend fun pickFolder(): String? = dialogs.openFolder()?.toString()

    override suspend fun create(folder: String, name: String, bytes: ByteArray): String {
        val uri = withContext(Dispatchers.IO) {
            val tree = Uri.parse(folder)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            try {
                // The provider picks another name when this one is taken.
                DocumentsContract.createDocument(resolver, parent, "application/pdf", name)
            } catch (failure: IOException) {
                throw FileAccessException(getString(Res.string.file_not_created, name), failure)
            } catch (failure: SecurityException) {
                throw FileAccessException(getString(Res.string.file_not_created, name), failure)
            }
        } ?: throw FileAccessException(getString(Res.string.file_not_created, name))
        write(uri.toString(), bytes)
        return uri.toString()
    }

    /** Asks to go on reading, and if possible writing, after a restart. */
    fun keepAccess(uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        for (flags in listOf(read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, read)) {
            try {
                resolver.takePersistableUriPermission(uri, flags)
                return
            } catch (_: SecurityException) {
                // Files shared by other apps are often open to this app only while it runs.
            }
        }
        lent += uri.toString()
    }
}
