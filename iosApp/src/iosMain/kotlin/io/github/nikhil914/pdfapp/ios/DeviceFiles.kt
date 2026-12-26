@file:OptIn(ExperimentalForeignApi::class)

package io.github.nikhil914.pdfapp.ios

import io.github.nikhil914.pdfapp.app.FileAccessException
import io.github.nikhil914.pdfapp.app.Files
import io.github.nikhil914.pdfapp.app.PdfFile
import io.github.nikhil914.pdfapp.app.freeName
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.file_moved
import io.github.nikhil914.pdfapp.app.resources.file_no_room
import io.github.nikhil914.pdfapp.app.resources.file_not_created
import io.github.nikhil914.pdfapp.app.resources.file_not_saved
import io.github.nikhil914.pdfapp.security.ui.FileKind
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSData
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDate
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UniformTypeIdentifiers.UTTypePDF
import platform.darwin.NSObject
import kotlin.coroutines.resume

/**
 * Files from the Files app. A location is a path. Access to a file outside the app ends with the app
 * unless a bookmark is kept, so there is one for each location.
 */
internal class DeviceFiles(private val screen: () -> UIViewController) : Files {
    private val settings = NSUserDefaults.standardUserDefaults

    // The dialog holds its delegate weakly.
    private var delegate: PickerDelegate? = null

    /** Remembers [url] and returns its location. */
    fun add(url: NSURL): String {
        val location = checkNotNull(url.path) { "not a file" }
        val bookmark = url.reachable {
            it.bookmarkDataWithOptions(0u, includingResourceValuesForKeys = null, relativeToURL = null, error = null)
        }
        if (bookmark != null) settings.setObject(bookmark, KEY + location)
        return location
    }

    private fun url(location: String): NSURL {
        val bookmark = settings.dataForKey(KEY + location)
        val known = bookmark?.let {
            NSURL.URLByResolvingBookmarkData(it, options = 0u, relativeToURL = null, bookmarkDataIsStale = null, error = null)
        }
        return known ?: NSURL.fileURLWithPath(location)
    }

    override suspend fun read(location: String): PdfFile = withContext(Dispatchers.IO) {
        val data = url(location).reachable { url ->
            var found: NSData? = null
            // Waits for files that are still on their way from iCloud.
            NSFileCoordinator(filePresenter = null).coordinateReadingItemAtURL(url, options = 0u, error = null) { place ->
                found = place?.let { NSData.dataWithContentsOfURL(it) }
            }
            found
        } ?: throw FileAccessException(getString(Res.string.file_moved))
        PdfFile(name(location), data.toByteArray())
    }

    override suspend fun write(location: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val written = url(location).reachable { url ->
            val data = bytes.toNSData()
            var done = false
            NSFileCoordinator(filePresenter = null).coordinateWritingItemAtURL(url, options = 0u, error = null) { place ->
                // Some places do not let the app put a new file in the old one's stead.
                if (place != null) {
                    done = data.writeToURL(place, NSDataWritingAtomic, null) || data.writeToURL(place, 0u, null)
                }
            }
            done
        }
        if (!written) throw FileAccessException(getString(Res.string.file_not_saved))
    }

    override suspend fun version(location: String): String? = withContext(Dispatchers.IO) {
        url(location).reachable { url ->
            val facts = url.path?.let { NSFileManager.defaultManager.attributesOfItemAtPath(it, null) }
            (facts?.get(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970?.toString()
        }
    }

    override suspend fun name(location: String): String = location.substringAfterLast('/')

    override suspend fun pickDocuments(): List<String> = open(listOf(UTTypePDF), many = true).map(::add)

    override suspend fun pickOther(endings: List<String>): String? =
        open(endings.mapNotNull { UTType.typeWithFilenameExtension(it) }, copy = true).firstOrNull()?.let(::add)

    override suspend fun pickPictures(): List<String> = open(listOf(UTTypeImage), many = true, copy = true).map(::add)

    override suspend fun pick(kind: FileKind): ByteArray? {
        val url = open(listOf(if (kind == FileKind.Picture) UTTypeImage else UTTypeItem), copy = true).firstOrNull() ?: return null
        // An unreadable file is reported by whoever asked, as one of the wrong kind.
        return withContext(Dispatchers.IO) { NSData.dataWithContentsOfURL(url)?.toByteArray() ?: ByteArray(0) }
    }

    /** iOS asks for a place only for a file that exists, so an empty one goes there first. */
    override suspend fun pickSave(name: String): String? {
        val empty = NSURL.fileURLWithPath(NSTemporaryDirectory() + name)
        if (!ByteArray(0).toNSData().writeToURL(empty, atomically = true)) throw FileAccessException(getString(Res.string.file_no_room))
        val chosen = show(UIDocumentPickerViewController(forExportingURLs = listOf(empty), asCopy = true)).firstOrNull()
        NSFileManager.defaultManager.removeItemAtURL(empty, null)
        return chosen?.let(::add)
    }

    override suspend fun pickFolder(): String? = open(listOf(UTTypeFolder)).firstOrNull()?.let(::add)

    override suspend fun create(folder: String, name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val created = url(folder).reachable { place ->
            val free = freeName(name) { NSFileManager.defaultManager.fileExistsAtPath("${place.path}/$it") }
            place.URLByAppendingPathComponent(free)?.takeIf { bytes.toNSData().writeToURL(it, atomically = true) }?.let(::add)
        }
        created ?: throw FileAccessException(getString(Res.string.file_not_created, name))
    }

    private suspend fun open(types: List<UTType>, many: Boolean = false, copy: Boolean = false): List<NSURL> =
        show(UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = copy).apply { allowsMultipleSelection = many })

    private suspend fun show(picker: UIDocumentPickerViewController): List<NSURL> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { waiting ->
            val answer = PickerDelegate { chosen ->
                delegate = null
                if (waiting.isActive) waiting.resume(chosen)
            }
            delegate = answer
            picker.delegate = answer
            screen().presentViewController(picker, animated = true, completion = null)
        }
    }

    private companion object {
        const val KEY = "bookmark:"
    }
}

/** Files outside the app can only be touched between these two calls. */
private inline fun <T> NSURL.reachable(block: (NSURL) -> T): T {
    val granted = startAccessingSecurityScopedResource()
    try {
        return block(this)
    } finally {
        if (granted) stopAccessingSecurityScopedResource()
    }
}

private class PickerDelegate(private val onAnswer: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) =
        onAnswer(didPickDocumentsAtURLs.filterIsInstance<NSURL>())

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = onAnswer(emptyList())
}
