package io.github.nikhil914.pdfapp.android

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import io.github.nikhil914.pdfapp.app.DocumentTab
import io.github.nikhil914.pdfapp.app.currentFile
import io.github.nikhil914.pdfapp.app.pageCount
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.file_not_shared
import io.github.nikhil914.pdfapp.app.resources.print_password
import io.github.nikhil914.pdfapp.engine.PdfEditException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/** Offers [tab] to other apps, unsaved changes included. Returns what went wrong, if anything. */
internal suspend fun share(activity: Activity, tab: DocumentTab): String? {
    val file = try {
        val bytes = tab.currentFile().bytes
        withContext(Dispatchers.IO) { copyForSharing(activity, tab.name, bytes) }
    } catch (failure: PdfEditException) {
        return failure.message
    } catch (_: IOException) {
        return getString(Res.string.file_not_shared)
    }
    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(PDF)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The share sheet reads the preview from here.
    send.clipData = ClipData.newRawUri(tab.name, uri)
    activity.startActivity(Intent.createChooser(send, null))
    return null
}

private fun copyForSharing(context: Context, name: String, bytes: ByteArray): File {
    val root = context.cacheDir.resolve("shared")
    // The receiving app may still be reading a recent one.
    val old = System.currentTimeMillis() - KEEP
    root.listFiles()?.filter { it.lastModified() < old }?.forEach(File::deleteRecursively)
    val folder = root.resolve(System.nanoTime().toString())
    if (!folder.mkdirs()) throw IOException("no folder")
    val safe = name.replace('/', '_').ifBlank { "Document" }
    val file = folder.resolve(if (safe.endsWith(".pdf", ignoreCase = true)) safe else "$safe.pdf")
    file.writeBytes(bytes)
    return file
}

/** Opens the system's print screen. Returns what went wrong, if anything. */
internal suspend fun print(activity: Activity, tab: DocumentTab): String? {
    val file = try {
        tab.currentFile()
    } catch (failure: PdfEditException) {
        return failure.message
    }
    // The print service reads the file itself and has no way to take a password.
    if (file.password != null) return getString(Res.string.print_password)
    activity.getSystemService(PrintManager::class.java)
        .print(tab.name, FilePrintAdapter(tab.name, file.bytes, tab.pageCount), null)
    return null
}

private class FilePrintAdapter(
    private val name: String,
    private val bytes: ByteArray,
    private val pages: Int,
) : PrintDocumentAdapter() {
    override fun onLayout(
        old: PrintAttributes?,
        new: PrintAttributes,
        cancelled: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancelled.isCanceled) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder(name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pages)
            .build()
        callback.onLayoutFinished(info, old != new)
    }

    override fun onWrite(
        ranges: Array<out PageRange>,
        target: ParcelFileDescriptor,
        cancelled: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        thread(name = "print") {
            try {
                FileOutputStream(target.fileDescriptor).use { it.write(bytes) }
                if (cancelled.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (failure: IOException) {
                if (cancelled.isCanceled) callback.onWriteCancelled() else callback.onWriteFailed(failure.message)
            }
        }
    }
}

private const val PDF = "application/pdf"
private const val KEEP = 24 * 60 * 60 * 1000L
