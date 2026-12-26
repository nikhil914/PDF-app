package io.github.nikhil914.pdfapp.ios

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.nikhil914.pdfapp.viewer.FileReadException
import io.github.nikhil914.pdfapp.viewer.ViewerApp
import io.github.nikhil914.pdfapp.viewer.ViewerFile
import io.github.nikhil914.pdfapp.viewer.ViewerStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypePDF
import platform.darwin.NSObject
import platform.posix.memcpy

/** Used from Swift, which owns the window. */
class IosApp {
    private val store = ViewerStore(KiteEngine(), CoroutineScope(SupervisorJob() + Dispatchers.Main))

    // The picker holds its delegate weakly.
    private val delegate = PickerDelegate(::open)

    val controller: UIViewController = ComposeUIViewController {
        ViewerApp(store, WELCOME, ::pick, ::openLink, ::copy, Modifier.safeDrawingPadding())
    }

    /** Also receives files that other apps hand over. */
    fun open(url: NSURL) = store.open { read(url) }

    private fun pick() {
        // A copy stays readable after the picker closes.
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypePDF), asCopy = true)
        picker.delegate = delegate
        controller.presentViewController(picker, animated = true, completion = null)
    }
}

private class PickerDelegate(private val onPick: (NSURL) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let(onPick)
    }
}

private suspend fun read(url: NSURL): ViewerFile = withContext(Dispatchers.Default) {
    // Files opened in place belong to another app until access is asked for.
    val granted = url.startAccessingSecurityScopedResource()
    try {
        val data = NSData.dataWithContentsOfURL(url) ?: throw FileReadException()
        ViewerFile(url.lastPathComponent ?: "PDF", data.toByteArray())
    } finally {
        if (granted) url.stopAccessingSecurityScopedResource()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}

private fun openLink(uri: String) {
    val url = NSURL.URLWithString(uri) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

private fun copy(text: String) {
    if (text.isNotEmpty()) UIPasteboard.generalPasteboard.string = text
}

private const val WELCOME = "Choose a file. It stays on this device.\nThe iOS version is for reading only."
