package io.github.nikhil914.pdfapp.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.print_cancel
import io.github.nikhil914.pdfapp.app.resources.print_not_prepared
import io.github.nikhil914.pdfapp.app.resources.print_page
import io.github.nikhil914.pdfapp.app.resources.print_title
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.desktop.DocumentPrinter
import io.github.nikhil914.pdfapp.desktop.PrintFailedException
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import java.awt.Window

/** One print job at a time. [scope] must run on the UI thread. */
internal class PrintController(
    private val engine: PdfEngine,
    private val scope: CoroutineScope,
    private val onFailure: (String) -> Unit,
) {
    private val mutablePage = MutableStateFlow<Int?>(null)
    private var job: Job? = null

    /** The page being sent, or null when nothing is printing. */
    val page: StateFlow<Int?> = mutablePage.asStateFlow()

    /** Prints [tab] as it is now, unsaved changes included. */
    fun print(tab: DocumentTab, owner: Window) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                val file = tab.currentFile()
                // A copy of its own, so the tab can change or close meanwhile.
                val document = engine.open(file.bytes, file.password)
                try {
                    val printer = DocumentPrinter(document, tab.name)
                    if (printer.askUser(owner)) printer.print { mutablePage.value = it }
                } finally {
                    document.close()
                }
            } catch (failure: PdfEditException) {
                onFailure(failure.message.orEmpty())
            } catch (_: PdfOpenException) {
                onFailure(getString(Res.string.print_not_prepared, tab.name))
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
                title = { Text(stringResource(Res.string.print_title)) },
                text = { Text(stringResource(Res.string.print_page, it + 1)) },
                confirmButton = { TextButton(printing::cancel) { Text(stringResource(Res.string.print_cancel)) } },
            )
        }
    }
}
