package io.github.nikhil914.pdfapp.engine.pdfium

import dev.nucleusframework.pdfium.FPDFDOC_ExitFormFillEnvironment
import dev.nucleusframework.pdfium.FPDFDOC_InitFormFillEnvironment
import dev.nucleusframework.pdfium.FPDF_FORMFILLINFO
import dev.nucleusframework.pdfium.FPDF_FORMFILLINFOHandler
import dev.nucleusframework.pdfium.FPDF_SetFormFieldHighlightAlpha

/** PDFium draws form fields only through a form environment. This one is for display. */
internal class FormLayer(document: Long) {
    private var info: FPDF_FORMFILLINFO? = null

    /** 0 when PDFium refuses the environment; pages then show without field values. */
    var handle: Long = 0L
        private set

    init {
        val handler = FPDF_FORMFILLINFOHandler().apply {
            FFI_Invalidate = { _, _, _, _, _, _ -> }
            FFI_SetCursor = { _, _ -> }
            FFI_SetTimer = { _, _, _ -> 0 }
            FFI_GetRotation = { _, _ -> 0 }
        }
        val struct = FPDF_FORMFILLINFO.create(handler)
        struct.version = 2
        info = struct
        handle = FPDFDOC_InitFormFillEnvironment(document, struct.pointer)
        if (handle != 0L) FPDF_SetFormFieldHighlightAlpha(handle, 0)
    }

    fun close() {
        if (handle != 0L) FPDFDOC_ExitFormFillEnvironment(handle)
        handle = 0L
        info?.release()
        info = null
    }
}
