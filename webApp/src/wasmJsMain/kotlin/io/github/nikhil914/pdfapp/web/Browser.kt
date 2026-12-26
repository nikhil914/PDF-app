package io.github.nikhil914.pdfapp.web

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.DragEvent
import org.w3c.dom.events.KeyboardEvent
import org.w3c.files.File
import org.w3c.files.get
import kotlin.js.Promise

fun acceptDroppedPdfs(onFile: (File) -> Unit) {
    document.addEventListener("dragover", { it.preventDefault() })
    document.addEventListener("drop", { event ->
        // Otherwise the browser leaves this page and shows the file itself.
        event.preventDefault()
        val files = (event as DragEvent).dataTransfer?.files
        for (index in 0 until (files?.length ?: 0)) files?.get(index)?.let(onFile)
    })
}

/** Takes Ctrl or Command with one of [keys] away from the browser. The action gets whether Shift was held. */
fun handleShortcuts(keys: Map<String, (shift: Boolean) -> Unit>) {
    window.addEventListener("keydown", { event ->
        val key = event as KeyboardEvent
        val action = keys[key.key.lowercase()]
        if (action != null && (key.ctrlKey || key.metaKey) && !key.altKey) {
            event.preventDefault()
            event.stopPropagation()
            action(key.shiftKey)
        }
    }, true)
}

/** Lets the browser ask before the page goes away while [isModified]. */
fun warnBeforeLeaving(isModified: () -> Boolean) {
    window.addEventListener("beforeunload", { if (isModified()) it.preventDefault() })
}

fun onHidden(action: () -> Unit) {
    document.addEventListener("visibilitychange", { if (isHidden()) action() })
}

fun openLink(uri: String) {
    window.open(uri, "_blank", "noopener,noreferrer")
}

fun copy(text: String) {
    if (text.isNotEmpty()) window.navigator.clipboard.writeText(text)
}

fun formatDateTime(millis: Long): String = dateTime(millis.toDouble())

/** True in the first window of this app, until it is closed. */
fun claimFirstWindow(): Promise<JsBoolean> = js(
    """
    new Promise(resolve => {
        if (!navigator.locks) return resolve(true);
        navigator.locks.request('pdf-app', { ifAvailable: true }, lock => {
            resolve(lock !== null);
            return lock === null ? null : new Promise(() => {});
        });
    })
    """,
)

fun now(): Long = time().toLong()

fun today(): String = js("new Date().toLocaleDateString(undefined, { dateStyle: 'medium' })")

private fun time(): Double = js("Date.now()")

private fun dateTime(millis: Double): String =
    js("new Date(millis).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })")

private fun isHidden(): Boolean = js("document.visibilityState === 'hidden'")
