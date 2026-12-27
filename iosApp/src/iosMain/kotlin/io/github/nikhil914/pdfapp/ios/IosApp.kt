package io.github.nikhil914.pdfapp.ios

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import io.github.nikhil914.pdfapp.app.App
import io.github.nikhil914.pdfapp.app.AppStore
import io.github.nikhil914.pdfapp.app.Previews
import io.github.nikhil914.pdfapp.app.ScanTools
import io.github.nikhil914.pdfapp.app.SpeechTools
import io.github.nikhil914.pdfapp.app.Toolbox
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.engine.kite.BuiltInOutliner
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDateFormatterStyle
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSURL
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController

/** Used from Swift, which owns the window. */
class IosApp {
    private val files = DeviceFiles(::topScreen)
    private val settings = DeviceFolder("settings")
    private val library = Library(DeviceText(settings, "library.json"))
    private val store = AppStore(
        engine = KiteEngine(),
        annotator = KiteAnnotator(BuiltInOutliner()),
        editor = KitePageEditor(),
        security = SecurityTools(KiteSecurity(), identities = null, SignatureBook(DeviceText(settings, "signatures.json"))),
        ai = null,
        library = library,
        files = files,
        drafts = Drafts(DeviceFolder("drafts")),
        // iOS does not tell apps who is using it.
        toolbox = Toolbox(
            DeviceText(settings, "tools.json"),
            author = "",
            now = ::now,
            formatDate = { format(it, NSDateFormatterShortStyle) },
        ),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        cacheBytes = MEMORY,
        historyBytes = MEMORY,
        now = ::now,
        today = { format(now(), NSDateFormatterNoStyle) },
        previews = Previews(DeviceFolder("previews")),
        speech = SpeechTools(DeviceSpeech(), DeviceText(settings, "speech.json")),
        scanning = ScanTools(storage = DeviceFolder("scan")),
    )

    val controller: UIViewController = ComposeUIViewController {
        App(store, library, ::openLink, ::copy, Modifier.safeDrawingPadding())
    }

    init {
        // From here on the system may stop the app without a word.
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, null) { store.keepDrafts() }
        store.recover()
    }

    /** Receives files that other apps hand over. */
    fun open(url: NSURL) = store.open(files.add(url))

    /** Dialogs of the app itself may lie over its first screen. */
    private fun topScreen(): UIViewController = generateSequence(controller) { it.presentedViewController }.last()
}

private fun now(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

private fun format(millis: Long, time: NSDateFormatterStyle): String =
    NSDateFormatter.localizedStringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0), NSDateFormatterMediumStyle, time)

private fun openLink(uri: String) {
    val url = NSURL.URLWithString(uri) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

private fun copy(text: String) {
    if (text.isNotEmpty()) UIPasteboard.generalPasteboard.string = text
}

private const val MEMORY = 128L shl 20
