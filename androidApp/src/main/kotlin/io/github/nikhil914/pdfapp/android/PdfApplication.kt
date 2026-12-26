package io.github.nikhil914.pdfapp.android

import android.app.ActivityManager
import android.app.Application
import io.github.nikhil914.pdfapp.app.AppStore
import io.github.nikhil914.pdfapp.data.FileTextStorage
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.text.DateFormat
import java.util.Date

/** Holds the open documents, so they survive rotation and other activity restarts. */
class PdfApplication : Application() {
    val library by lazy { Library(FileTextStorage(filesDir.resolve("library.json"))) }

    val dialogs = SystemDialogs()
    val files by lazy { ContentFiles(contentResolver, dialogs) }

    val store by lazy {
        val memory = getSystemService(ActivityManager::class.java).memoryClass.toLong() shl 20
        AppStore(
            engine = PdfiumEngine(),
            annotator = KiteAnnotator(),
            editor = KitePageEditor(),
            library = library,
            files = files,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            cacheBytes = (memory / 3).coerceAtMost(128L shl 20),
            now = System::currentTimeMillis,
            today = { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()) },
        )
    }
}
