package io.github.nikhil914.pdfapp.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.nikhil914.pdfapp.viewer.ViewerApp
import io.github.nikhil914.pdfapp.viewer.ViewerStore
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.w3c.files.File

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val store = ViewerStore(KiteEngine(), scope)
    val open = { file: File -> store.open { file.read() } }
    acceptDroppedPdfs(open)
    scope.launch {
        store.state.map { it.document?.name }.distinctUntilChanged().collect { name ->
            document.title = if (name == null) "PDF App" else "$name - PDF App"
        }
    }
    ComposeViewport { ViewerApp(store, WELCOME, { pickPdf(open) }, ::openLink, ::copy) }
}

private const val WELCOME =
    "Choose a file or drop it here. It is read in this browser and not uploaded.\nThe web version is for reading only."
