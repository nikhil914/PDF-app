package io.github.nikhil914.pdfapp.android

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.nikhil914.pdfapp.app.App
import io.github.nikhil914.pdfapp.app.AppStore

class MainActivity : ComponentActivity() {
    private val app get() = application as PdfApplication
    private val store: AppStore get() = app.store

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach(::open)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            openFrom(intent)
        } else if (store.state.value.tabs.isEmpty()) {
            // The process was stopped in the background.
            savedInstanceState.getStringArrayList(OPEN_TABS)?.forEach(store::open)
        }
        setContent {
            val state by store.state.collectAsState()
            BackHandler(enabled = state.active != null) { store.show(null) }
            App(
                store = store,
                library = app.library,
                onPick = { picker.launch(arrayOf("application/pdf")) },
                onOpenUri = ::browse,
                onCopy = ::copy,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(OPEN_TABS, ArrayList(store.state.value.tabs.map { it.location }))
    }

    private fun openFrom(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let(::open)
    }

    private fun open(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Files shared by other apps are readable only while this app stays open.
        }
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
    }
}
