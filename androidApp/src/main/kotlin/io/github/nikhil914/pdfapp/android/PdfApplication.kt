package io.github.nikhil914.pdfapp.android

import android.app.ActivityManager
import android.app.Application
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.UrlConnectionHttp
import io.github.nikhil914.pdfapp.app.AppStore
import io.github.nikhil914.pdfapp.app.Previews
import io.github.nikhil914.pdfapp.app.ReceivedFiles
import io.github.nikhil914.pdfapp.app.ScanTools
import io.github.nikhil914.pdfapp.app.SpeechTools
import io.github.nikhil914.pdfapp.app.Toolbox
import io.github.nikhil914.pdfapp.data.FileTextStorage
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.FileDraftStorage
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.kite.Pkcs12Reader
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.ocr.OnnxJavaRuntime
import io.github.nikhil914.pdfapp.ocr.bundledOcr
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.text.DateFormat
import java.util.Date

/** Holds the open documents, so they survive rotation and other activity restarts. */
class PdfApplication : Application() {
    val library by lazy { Library(FileTextStorage(filesDir.resolve("library.json"))) }

    val dialogs = SystemDialogs()
    val files by lazy { ContentFiles(contentResolver, dialogs, ReceivedFiles(FileDraftStorage(filesDir.resolve("received")))) }
    val camera by lazy { DeviceCamera(this, dialogs) }

    /** Null until the store is there, so that asking for it does not open anything. */
    internal var readAloud: ReadAloud? = null
        private set

    val store by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val memory = getSystemService(ActivityManager::class.java).memoryClass.toLong() shl 20
        AppStore(
            engine = PdfiumEngine(),
            annotator = KiteAnnotator(PaintOutliner),
            editor = KitePageEditor(),
            security = SecurityTools(KiteSecurity(), Pkcs12Reader, SignatureBook(FileTextStorage(filesDir.resolve("signatures.json")))),
            ai = AiConnections(
                storage = FileTextStorage(filesDir.resolve("ai.json")),
                secrets = KeystoreSecrets(filesDir.resolve("keys")),
                http = UrlConnectionHttp(),
                canRunHere = false,
            ),
            library = library,
            files = files,
            drafts = Drafts(FileDraftStorage(filesDir.resolve("drafts"))),
            toolbox = Toolbox(
                storage = FileTextStorage(filesDir.resolve("tools.json")),
                // Android does not tell apps who is using it.
                author = "",
                now = System::currentTimeMillis,
                formatDate = { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) },
            ),
            scope = scope,
            cacheBytes = (memory / 3).coerceAtMost(128L shl 20),
            now = System::currentTimeMillis,
            today = { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()) },
            previews = Previews(FileDraftStorage(cacheDir.resolve("previews"))),
            speech = SpeechTools(DeviceSpeech(this), FileTextStorage(filesDir.resolve("speech.json"))),
            // The slower cores of a phone would hold up the fast ones.
            ocr = bundledOcr(OnnxJavaRuntime((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))),
            scanning = ScanTools(camera, FileDraftStorage(filesDir.resolve("scan"))),
        ).also { store ->
            store.recover()
            readAloud = store.narrator?.let { ReadAloud(this, it, scope) }
        }
    }
}
