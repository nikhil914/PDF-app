package io.github.nikhil914.pdfapp.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.desktop.DocumentPrinter
import io.github.nikhil914.pdfapp.desktop.PrintFailedException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.awt.Window

/** One print job at a time. [scope] must run on the UI thread. */
internal class PrintController(private val scope: CoroutineScope, private val onFailure: (String) -> Unit) {
    private val mutablePage = MutableStateFlow<Int?>(null)
    private var job: Job? = null

    /** The page being sent, or null when nothing is printing. */
    val page: StateFlow<Int?> = mutablePage.asStateFlow()

    fun print(document: PdfDocumentHandle, name: String, owner: Window) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                val printer = DocumentPrinter(document, name)
                if (printer.askUser(owner)) printer.print { mutablePage.value = it }
            } catch (failure: PrintFailedException) {
                onFailure(failure.message.orEmpty())
            } finally {
                mutablePage.value = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }
}

@Composable
internal fun PrintProgress(printing: PrintController) {
    val page by printing.page.collectAsState()
    page?.let {
        PdfAppTheme {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Printing") },
                text = { Text("Sending page ${it + 1} to the printer.") },
                confirmButton = { TextButton(printing::cancel) { Text("Cancel") } },
            )
        }
    }
}
