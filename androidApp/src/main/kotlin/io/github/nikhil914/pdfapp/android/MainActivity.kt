package io.github.nikhil914.pdfapp.android

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import io.github.nikhil914.pdfapp.app.App
import io.github.nikhil914.pdfapp.app.AppStore
import io.github.nikhil914.pdfapp.app.TabAction
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.BackStack
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), SystemDialogs.Host {
    private val app get() = application as PdfApplication
    private val store: AppStore get() = app.store

    private val documents = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!app.dialogs.deliver(uris)) uris.forEach(::open)
    }
    private val otherDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        app.dialogs.deliver(listOfNotNull(uri))
    }
    private val pictures = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        app.dialogs.deliver(uris)
    }
    private val newDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf"), ::created)

    // With a more exact type some providers would add an ending of their own to the name.
    private val newOther = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), ::created)

    private fun created(uri: Uri?) {
        if (!app.dialogs.deliver(listOfNotNull(uri)) && uri != null) {
            store.fail("The app was restarted before the file could be saved, so the new file is empty.")
        }
    }
    private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        app.dialogs.deliver(listOfNotNull(uri))
    }

    private val file = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        app.dialogs.deliver(listOfNotNull(uri))
    }

    private val scanner = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val scan = if (result.resultCode == RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(result.data) else null
        photographed(scan?.pages.orEmpty().map { it.imageUri }, finished = true)
    }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        photographed(if (taken) listOf(app.camera.photo) else emptyList(), finished = false)
    }

    /** The system may have stopped the app while the camera was open. The pages still go into the scan. */
    private fun photographed(pictures: List<Uri>, finished: Boolean) {
        if (!app.dialogs.deliver(pictures) && pictures.isNotEmpty()) store.scans.receive { app.camera.read(pictures, finished) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app.dialogs.host = this
        if (savedInstanceState == null) {
            openFrom(intent)
        } else if (store.state.value.tabs.isEmpty()) {
            // The process was stopped in the background.
            savedInstanceState.getStringArrayList(OPEN_TABS)?.let { store.reopen(it, savedInstanceState.getString(ACTIVE_TAB)) }
        }
        setContent {
            val back = remember { BackStack() }
            BackHandler(back.enabled) { back.goBack() }
            App(
                store = store,
                library = app.library,
                onOpenUri = ::browse,
                onCopy = ::copy,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                actions = remember {
                    listOf(
                        TabAction("Share…", AppIcons.Share) { tab -> lifecycleScope.launch { share(this@MainActivity, tab)?.let(store::fail) } },
                        TabAction("Print…", AppIcons.Print) { tab -> lifecycleScope.launch { print(this@MainActivity, tab)?.let(store::fail) } },
                    )
                },
                back = back,
                onDark = ::colourBars,
            )
        }
    }

    /** The icons in the bars of the system must stand out from the app's colours, which need not be the system's. */
    private fun colourBars(dark: Boolean) {
        val transparent = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark })
    }

    override fun onStop() {
        super.onStop()
        store.keepDrafts()
    }

    override fun onDestroy() {
        if (app.dialogs.host === this) app.dialogs.host = null
        super.onDestroy()
    }

    override fun openDocuments() = documents.launch(arrayOf("application/pdf"))

    override fun openOther() = otherDocument.launch(arrayOf("*/*"))

    override fun openPictures() = pictures.launch(arrayOf("image/jpeg", "image/png"))

    override fun createDocument(name: String) =
        (if (name.endsWith(".pdf", ignoreCase = true)) newDocument else newOther).launch(name)

    override fun openFolder() = folder.launch(null)

    override fun openFile(type: String) = file.launch(arrayOf(type))

    override fun scanPages(limit: Int?) {
        val options = GmsDocumentScannerOptions.Builder()
            // It finds, cuts out and turns pages. Filters are left to the app, where they can still be changed.
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setGalleryImportAllowed(true)
        limit?.let(options::setPageLimit)
        // Fails without Google Play services and on phones with very little memory.
        GmsDocumentScanning.getClient(options.build()).getStartScanIntent(this)
            .addOnSuccessListener(this) { scanner.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener(this) { app.dialogs.refuse() }
    }

    override fun takePhoto() = try {
        camera.launch(app.camera.newPhoto())
    } catch (_: ActivityNotFoundException) {
        app.dialogs.refuse()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(OPEN_TABS, ArrayList(store.state.value.tabs.map { it.location }))
        outState.putString(ACTIVE_TAB, store.state.value.active?.location)
    }

    private fun openFrom(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // Another app must not be able to point this one at its own private files.
        uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority != "$packageName.files" }.forEach(::open)
    }

    private fun open(uri: Uri) {
        app.files.keepAccess(uri)
        store.open(uri.toString())
    }

    private fun browse(uri: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
        } catch (_: ActivityNotFoundException) {
            store.fail("No app on this device can open $uri")
        }
    }

    private fun copy(text: String) {
        if (text.isEmpty()) return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("PDF text", text))
    }

    private companion object {
        const val OPEN_TABS = "open-tabs"
        const val ACTIVE_TAB = "active-tab"

        // What the system puts behind its three buttons unless told otherwise.
        val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
    }
}
