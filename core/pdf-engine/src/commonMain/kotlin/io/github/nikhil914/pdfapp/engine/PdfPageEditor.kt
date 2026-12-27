package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.OutlineNode
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.ViewRect

/**
 * Changes pages and returns whole new files. An encrypted document stays encrypted with its own
 * passwords, and what was removed is not left in the new file. Existing digital signatures stop
 * being valid. Every function throws [PageEditException] when a file cannot be changed.
 */
interface PdfPageEditor {
    suspend fun inspect(document: DocumentFile): EditInfo

    /**
     * Writes the pages of [plan], which must not be empty, into a copy of [document], or into a new
     * file when it is null. [others] holds the PDF and image files that the plan names.
     */
    suspend fun arrange(document: DocumentFile?, plan: PagePlan, others: Map<SourceId, DocumentFile> = emptyMap()): ByteArray

    /** Draws [mark] on [pages]. Page numbers count through [pages] in ascending order. */
    suspend fun addMark(document: DocumentFile, pages: Set<Int>, mark: PageMark): ByteArray

    /** Marks this app added earlier. Those of other apps are part of the page and cannot be told apart. */
    suspend fun marks(document: DocumentFile): List<PlacedMark>

    suspend fun removeMarks(document: DocumentFile, ids: Set<String>): ByteArray

    /**
     * Adds text that can be found, selected and copied but is not seen, such as what was read from a
     * scan. The keys of [pages] are page numbers. Without any, this only checks that the document may
     * be changed.
     */
    suspend fun addHiddenText(document: DocumentFile, pages: Map<Int, List<HiddenLine>>): ByteArray

    suspend fun compress(document: DocumentFile, level: Compression): ByteArray

    /** The upright size of an image file in pixels, or null when it is not an image this app reads. */
    suspend fun imageSize(bytes: ByteArray): PdfPageSize?
}

/** Words in the order they are read. */
class HiddenLine(val words: List<HiddenWord>)

/** [box] is in points from the top left corner of the page as shown. */
class HiddenWord(val text: String, val box: ViewRect, val rightToLeft: Boolean = false)

data class EditInfo(
    val pageSizes: List<PdfPageSize>,
    val outline: List<OutlineNode>,
    /** Saving a change makes these signatures invalid. */
    val signed: Boolean,
    /** The author's settings let the opener rearrange pages. */
    val mayArrange: Boolean,
    /** The author's settings let the opener change what pages show. */
    val mayModify: Boolean,
)

enum class MarkKind { Watermark, HeaderFooter, TextBox, Picture }

data class PlacedMark(
    val id: String,
    val kind: MarkKind,
    val pages: List<Int>,
    /** The mark as it was made, when it is a text box that can be edited again. */
    val textBox: PageMark.TextBox? = null,
)

/** [imageDpi] caps the resolution of pictures as printed; null leaves pictures alone. */
enum class Compression(val imageDpi: Int?, val jpegQuality: Int) {
    Lossless(null, 100),
    High(220, 85),
    Medium(150, 75),
    Small(96, 60),
}

class PageEditException(val reason: Reason, val detail: String = "", cause: Throwable? = null) :
    Exception("$reason $detail".trim(), cause) {
    enum class Reason {
        WrongPassword,
        Damaged,

        /** Protected with RC4, which can be read but not written. */
        OldEncryption,

        /** The author's settings forbid the change. */
        NotAllowed,

        /** An image file in a format this app does not read. */
        UnknownImage,

        /** The built-in font has no shape for the characters in [detail]. */
        MissingCharacters,
    }
}
