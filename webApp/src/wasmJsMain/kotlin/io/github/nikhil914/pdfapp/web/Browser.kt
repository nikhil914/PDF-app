package io.github.nikhil914.pdfapp.web

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.suspendCancellableCoroutine
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.w3c.dom.DragEvent
import org.w3c.dom.HTMLInputElement
import org.w3c.files.File
import org.w3c.files.FileReader
import org.w3c.files.get
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class FileReadException : Exception()

/** Shows the browser's file dialog. A cancelled dialog calls nothing. */
fun pickPdf(onFile: (File) -> Unit) {
    val input = document.createElement("input") as HTMLInputElement
    input.type = "file"
    input.accept = "application/pdf,.pdf"
    input.onchange = { input.files?.get(0)?.let(onFile) }
    input.click()
}

fun acceptDroppedPdfs(onFile: (File) -> Unit) {
    document.addEventListener("dragover", { it.preventDefault() })
    document.addEventListener("drop", { event ->
        // Otherwise the browser leaves this page and shows the file itself.
        event.preventDefault()
        (event as DragEvent).dataTransfer?.files?.get(0)?.let(onFile)
    })
}

suspend fun File.read(): WebFile = suspendCancellableCoroutine { continuation ->
    val reader = FileReader()
    reader.onload = {
        continuation.resume(WebFile(name, Int8Array(reader.result as ArrayBuffer).toByteArray()))
    }
    reader.onerror = { continuation.resumeWithException(FileReadException()) }
    reader.readAsArrayBuffer(this)
}

/** A document must not be able to run scripts in this page. */
fun openLink(uri: String) {
    if (uri.substringBefore(':', "").lowercase() in setOf("http", "https", "mailto")) {
        window.open(uri, "_blank", "noopener,noreferrer")
    }
}

fun copy(text: String) {
    if (text.isNotEmpty()) window.navigator.clipboard.writeText(text)
}
