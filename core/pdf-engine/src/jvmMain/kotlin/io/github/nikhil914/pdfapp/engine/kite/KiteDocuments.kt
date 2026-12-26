package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PageEditException.Reason
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.KiteWrongPasswordException
import io.github.yuroyami.kitepdf.core.PdfFormatException
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.writer.PdfEditor
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

internal fun DocumentFile.openForEditing(): PdfDocument = try {
    PdfDocument.open(bytes, password.orEmpty()).also { if (it.pages.isEmpty()) throw PageEditException(Reason.Damaged) }
} catch (failure: KiteWrongPasswordException) {
    throw PageEditException(Reason.WrongPassword, cause = failure)
} catch (failure: PdfFormatException) {
    throw PageEditException(Reason.Damaged, cause = failure)
}

@OptIn(KiteRawApi::class)
internal fun PdfDocument.editor(): PdfEditor = try {
    edit(SecureRandom().asKotlinRandom())
} catch (failure: IllegalArgumentException) {
    throw PageEditException(Reason.OldEncryption, cause = failure)
}

@OptIn(KiteRawApi::class)
internal fun PdfPage.requireReference(): PdfReference = reference ?: throw PageEditException(Reason.Damaged)

/** The page's own entries together with those it inherits, without its parent. */
@OptIn(KiteRawApi::class)
internal fun PdfDocument.completePage(page: PdfPage): LinkedHashMap<String, PdfObject> {
    val own = resolve(page.requireReference()) as? PdfDictionary ?: throw PageEditException(Reason.Damaged)
    val entries = LinkedHashMap(own.map)
    entries.remove("Parent")
    if ("MediaBox" !in entries) entries["MediaBox"] = page.mediaBox.toPdfArray()
    if ("CropBox" !in entries && page.cropBox != page.mediaBox) entries["CropBox"] = page.cropBox.toPdfArray()
    if ("Resources" !in entries) entries["Resources"] = page.resources ?: PdfDictionary(emptyMap())
    if ("Rotate" !in entries && page.rotation != 0) entries["Rotate"] = PdfInt(page.rotation.toLong())
    return entries
}

internal val PdfPage.geometry: PageGeometry
    get() = PageGeometry(
        displayBox.let { PdfRect(it.left.toFloat(), it.bottom.toFloat(), it.right.toFloat(), it.top.toFloat()) },
        PageRotation.ofQuarterTurns(rotationNormalized / 90),
    )

internal fun KiteRectangle.toPdfArray() = numbers(left, bottom, right, top)

internal fun PdfRect.toPdfArray() = numbers(left.toDouble(), bottom.toDouble(), right.toDouble(), top.toDouble())

internal fun numbers(vararg values: Double) = PdfArray(values.map(::PdfReal))

internal fun dictionary(vararg entries: Pair<String, PdfObject>) = PdfDictionary(linkedMapOf(*entries))

internal fun PdfDictionary.with(key: String, value: PdfObject?): PdfDictionary {
    val entries = LinkedHashMap(map)
    if (value == null) entries.remove(key) else entries[key] = value
    return PdfDictionary(entries)
}

internal fun PdfObject.references(visit: (PdfReference) -> Unit) {
    when (this) {
        is PdfReference -> visit(this)
        is PdfArray -> items.forEach { it.references(visit) }
        is PdfDictionary -> map.values.forEach { it.references(visit) }
        is PdfStream -> dict.references(visit)
        else -> Unit
    }
}
