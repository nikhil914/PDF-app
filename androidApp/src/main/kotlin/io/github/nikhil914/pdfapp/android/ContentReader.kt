package io.github.nikhil914.pdfapp.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import io.github.nikhil914.pdfapp.app.FileReadException
import io.github.nikhil914.pdfapp.app.FileReader
import io.github.nikhil914.pdfapp.app.PdfFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class ContentReader(private val resolver: ContentResolver) : FileReader {
    override suspend fun read(location: String): PdfFile = withContext(Dispatchers.IO) {
        val uri = Uri.parse(location)
        try {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw FileReadException("The file could not be read.")
            PdfFile(displayName(uri), bytes)
        } catch (failure: SecurityException) {
            throw FileReadException("Access to this file has ended. Open it again from its folder.", failure)
        } catch (failure: IOException) {
            throw FileReadException("The file could not be read. It may have been moved or deleted.", failure)
        } catch (failure: OutOfMemoryError) {
            throw FileReadException("The file is too large for the memory on this device.", failure)
        }
    }

    private fun displayName(uri: Uri): String {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
        return name ?: uri.lastPathSegment ?: "Document"
    }
}
