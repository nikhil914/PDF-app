package io.github.nikhil914.pdfapp.engine.pdfium

import dev.nucleusframework.pdfium.FPDF_ERR_PASSWORD
import dev.nucleusframework.pdfium.FPDF_ERR_SECURITY
import dev.nucleusframework.pdfium.FPDF_GetLastError
import dev.nucleusframework.pdfium.FPDF_InitLibrary
import dev.nucleusframework.pdfium.FPDF_LoadMemDocument64
import dev.nucleusframework.pdfium.PdfiumLibrary
import dev.nucleusframework.pdfium.PdfiumMemory
import dev.nucleusframework.pdfium.allocUtf8
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.yuroyami.kitepdf.KitePDF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class PdfiumEngine : PdfEngine {
    // Not cancellable: a document opened for a cancelled caller would never be closed.
    override suspend fun open(bytes: ByteArray, password: String?): PdfDocumentHandle = withContext(NonCancellable) {
        try {
            openWithPdfium(bytes, password, repaired = false)
        } catch (failure: PdfOpenException) {
            if (failure.reason == Reason.PasswordRequired || failure.reason == Reason.WrongPassword) throw failure
            passwordProblem(bytes, password)?.let { throw it }
            if (failure.reason != Reason.Damaged) throw failure
            val rebuilt = withContext(Dispatchers.Default) { rebuild(bytes) } ?: throw failure
            openWithPdfium(rebuilt, null, repaired = true)
        }
    }

    /**
     * PDFium keeps its last error in the one Windows has for each thread, which Java can overwrite
     * before it is read. A locked file then looks damaged, so KitePDF is asked as well.
     */
    internal suspend fun passwordProblem(bytes: ByteArray, password: String?): PdfOpenException? = try {
        KiteEngine().open(bytes, password).close()
        null
    } catch (failure: PdfOpenException) {
        failure.takeIf { it.reason == Reason.PasswordRequired || it.reason == Reason.WrongPassword }
    }

    private suspend fun openWithPdfium(bytes: ByteArray, password: String?, repaired: Boolean) = PdfiumThread.run {
        initialize()
        load(bytes, password, repaired)
    }

    /** KitePDF recovers files that lost their trailer, which PDFium gives up on. */
    private fun rebuild(bytes: ByteArray): ByteArray? = runCatching {
        KitePDF.open(bytes).takeIf { it.pages.isNotEmpty() }?.edit()?.saveRewritten()
    }.getOrNull()

    private fun load(bytes: ByteArray, password: String?, repaired: Boolean): PdfiumDocument {
        if (bytes.isEmpty()) throw PdfOpenException(Reason.Damaged)
        // PDFium reads from this memory for as long as the document is open.
        val data = PdfiumMemory.alloc(bytes.size)
        if (data == 0L) throw OutOfMemoryError("No native memory for a ${bytes.size} byte document")
        PdfiumMemory.write(data, bytes)
        val secret = PdfiumMemory.allocUtf8(password)
        val document = FPDF_LoadMemDocument64(data, bytes.size.toLong(), secret)
        val error = if (document == 0L) FPDF_GetLastError().toInt() else 0
        PdfiumMemory.free(secret)
        if (document == 0L) {
            PdfiumMemory.free(data)
            throw PdfOpenException(
                when (error) {
                    FPDF_ERR_PASSWORD -> if (password == null) Reason.PasswordRequired else Reason.WrongPassword
                    FPDF_ERR_SECURITY -> Reason.Unsupported
                    else -> Reason.Damaged
                },
            )
        }
        return PdfiumDocument(document, data, repaired)
    }

    private companion object {
        private var initialized = false

        fun initialize() {
            if (initialized) return
            PdfiumLibrary.ensureLoaded()
            FPDF_InitLibrary()
            initialized = true
        }
    }
}
