package io.github.nikhil914.pdfapp.web

import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.nikhil914.pdfapp.reader.ReaderSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WebFile(val name: String, val bytes: ByteArray)

class OpenDocument(val name: String, val session: ReaderSession)

class PasswordRequest(val file: WebFile, val wrong: Boolean)

data class WebState(
    val document: OpenDocument? = null,
    val opening: Boolean = false,
    val password: PasswordRequest? = null,
    val error: String? = null,
)

/** The one open document. A page cannot reopen files by itself, so there is no list of recent ones. */
class WebStore(private val engine: PdfEngine, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(WebState())
    private var openJob: Job? = null

    val state: StateFlow<WebState> = mutableState.asStateFlow()

    /** Opens what [read] returns, unless another file is still opening. */
    fun open(read: suspend () -> WebFile) {
        if (openJob?.isActive == true) return
        openJob = scope.launch {
            val file = try {
                read()
            } catch (_: FileReadException) {
                return@launch fail("That file could not be read.")
            }
            openFile(file, null)
        }
    }

    fun submitPassword(password: String) {
        val request = state.value.password ?: return
        if (openJob?.isActive == true) return
        openJob = scope.launch { openFile(request.file, password) }
    }

    fun cancelPassword() = mutableState.update { it.copy(password = null) }

    fun dismissError() = mutableState.update { it.copy(error = null) }

    fun fail(message: String) = mutableState.update { it.copy(error = message) }

    private suspend fun openFile(file: WebFile, password: String?) {
        mutableState.update { it.copy(opening = true) }
        try {
            val document = engine.open(file.bytes, password)
            val previous = state.value.document
            val session = ReaderSession(document, scope, file.name, cacheBytes = CACHE_BYTES)
            mutableState.update { it.copy(document = OpenDocument(file.name, session), password = null) }
            previous?.session?.close()
        } catch (failure: PdfOpenException) {
            when (failure.reason) {
                Reason.PasswordRequired, Reason.WrongPassword ->
                    mutableState.update { it.copy(password = PasswordRequest(file, failure.reason == Reason.WrongPassword)) }
                Reason.Damaged -> fail("${file.name} is damaged or is not a PDF.")
                Reason.Unsupported -> fail("${file.name} uses a kind of protection this app cannot open.")
            }
        } finally {
            mutableState.update { it.copy(opening = false) }
        }
    }

    private companion object {
        const val CACHE_BYTES = 128L shl 20
    }
}
