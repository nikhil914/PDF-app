package io.github.nikhil914.pdfapp.android

import android.net.Uri
import kotlinx.coroutines.CompletableDeferred

/** Connects code that waits for a file dialog to whichever activity is on screen when it closes. */
class SystemDialogs {
    interface Host {
        fun openDocuments()

        fun openOther()

        fun openPictures()

        fun createDocument(name: String)

        fun openFolder()

        fun openFile(type: String)
    }

    var host: Host? = null
    private var waiting: CompletableDeferred<List<Uri>>? = null

    suspend fun openDocuments(): List<Uri> = ask { openDocuments() }

    suspend fun openOther(): Uri? = ask { openOther() }.firstOrNull()

    suspend fun openPictures(): List<Uri> = ask { openPictures() }

    suspend fun createDocument(name: String): Uri? = ask { createDocument(name) }.firstOrNull()

    suspend fun openFolder(): Uri? = ask { openFolder() }.firstOrNull()

    suspend fun openFile(type: String): Uri? = ask { openFile(type) }.firstOrNull()

    /** False when nobody is waiting, because the app was restarted while the dialog was open. */
    fun deliver(uris: List<Uri>): Boolean = waiting?.complete(uris) ?: false

    private suspend fun ask(show: Host.() -> Unit): List<Uri> {
        val target = host ?: return emptyList()
        waiting?.complete(emptyList())
        val answer = CompletableDeferred<List<Uri>>()
        waiting = answer
        target.show()
        return try {
            answer.await()
        } finally {
            if (waiting === answer) waiting = null
        }
    }
}
