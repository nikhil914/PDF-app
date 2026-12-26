package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfEngine
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfOpenException.Reason
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteWrongPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads and draws with KitePDF alone, for platforms without PDFium. It runs anywhere Kotlin does,
 * but is slower and its drawing has seen fewer real files.
 */
class KiteEngine : PdfEngine {
    override suspend fun open(bytes: ByteArray, password: String?): PdfDocumentHandle = withContext(Dispatchers.Default) {
        if (bytes.isEmpty()) throw PdfOpenException(Reason.Damaged)
        // The library keeps the array it is given.
        val copy = bytes.copyOf()
        val document = try {
            if (password == null) PdfDocument.open(copy) else PdfDocument.open(copy, password, null)
        } catch (failure: KiteWrongPasswordException) {
            throw PdfOpenException(if (password == null) Reason.PasswordRequired else Reason.WrongPassword, failure)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw PdfOpenException(Reason.Damaged, failure)
        }
        if (!document.isAuthenticated) {
            throw PdfOpenException(if (password == null) Reason.PasswordRequired else Reason.WrongPassword)
        }
        try {
            KiteDocument(document)
        } catch (failure: RuntimeException) {
            throw PdfOpenException(Reason.Damaged, failure)
        }
    }
}
