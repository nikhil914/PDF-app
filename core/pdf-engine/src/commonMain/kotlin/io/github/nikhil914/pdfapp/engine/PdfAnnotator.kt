package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.PathStep

/** A whole PDF file in memory. [bytes] must not be changed. */
class DocumentFile(val bytes: ByteArray, val password: String? = null)

/** The annotations stored in a file. */
class FileAnnotations(
    val annotations: AnnotationSet = AnnotationSet(),
    /** Where each one is in its page's annotation list, together with its pop-up and replies. */
    val positions: Map<String, List<Int>> = emptyMap(),
    /** Why this file must not be annotated, in words for the reader; null when it may be. */
    val refusal: String? = null,
)

interface PdfAnnotator {
    /** @throws PdfEditException when the file cannot be read */
    suspend fun read(file: DocumentFile): FileAnnotations

    /**
     * Returns [file] with [changes] appended to it. What was there stays byte for byte, so existing
     * signatures still cover what they signed.
     *
     * @throws PdfEditException when the file cannot be changed
     */
    suspend fun write(file: DocumentFile, changes: AnnotationChanges): DocumentFile
}

/**
 * Turns text into shapes, for letters the standard PDF fonts do not have. The baseline starts at
 * the origin, y points up and [size] is in points.
 */
fun interface GlyphOutliner {
    /** Called before [outline], for fonts that take time to load. */
    suspend fun prepare() = Unit

    fun outline(text: String, size: Float, bold: Boolean): List<PathStep>
}

class PdfEditException(message: String, cause: Throwable? = null) : Exception(message, cause)
