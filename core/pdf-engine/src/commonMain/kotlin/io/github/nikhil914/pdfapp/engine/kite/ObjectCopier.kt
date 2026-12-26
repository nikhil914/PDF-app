package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfNull
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.writer.PdfEditor

/**
 * Copies objects of [source] into [editor], each one once. References to objects that it does not
 * [own][owns] go through [other].
 */
@OptIn(KiteRawApi::class)
internal class ObjectCopier(
    private val source: PdfDocument,
    private val editor: PdfEditor,
    private val owns: (PdfReference) -> Boolean,
    private val other: (PdfReference) -> PdfObject,
    private val rewrite: (PdfReference, PdfObject) -> PdfObject = { _, value -> value },
) {
    private val copies = HashMap<Long, PdfObject>()
    private val waiting = ArrayDeque<Pair<PdfReference, PdfReference>>()

    fun replace(original: PdfReference, copy: PdfObject) {
        copies[original.objectNumber] = copy
    }

    fun copyOf(original: PdfReference): PdfReference? = copies[original.objectNumber] as? PdfReference

    fun copy(value: PdfObject): PdfObject {
        val result = remap(value)
        while (waiting.isNotEmpty()) {
            val (from, to) = waiting.removeFirst()
            editor.updateObject(to, remap(rewrite(from, source.read(from))))
        }
        return result
    }

    private fun remap(value: PdfObject): PdfObject = when (value) {
        is PdfReference -> copies[value.objectNumber] ?: start(value).also { copies[value.objectNumber] = it }
        is PdfArray -> PdfArray(value.items.map(::remap))
        is PdfDictionary -> remapEntries(value)
        is PdfStream -> PdfStream(remapEntries(value.dict)) { value.rawBytes }
        else -> value
    }

    private fun remapEntries(value: PdfDictionary) = PdfDictionary(value.map.mapValuesTo(LinkedHashMap()) { remap(it.value) })

    private fun start(reference: PdfReference): PdfObject {
        if (!owns(reference)) return other(reference)
        if (source.read(reference) == PdfNull) return PdfNull
        return editor.allocateReference().also { waiting += reference to it }
    }

    companion object {
        /** Copies whatever pages draw with, and nothing that leads back to other pages. */
        fun forContent(source: PdfDocument, editor: PdfEditor) = ObjectCopier(
            source,
            editor,
            owns = { (source.read(it) as? PdfDictionary)?.getName("Type") !in PAGE_TREE },
            other = { PdfNull },
        )

        private val PAGE_TREE = setOf("Page", "Pages", "Catalog")
    }
}

/** An object that cannot be read counts as missing, as the PDF rules have it. */
@OptIn(KiteRawApi::class)
internal fun PdfDocument.read(reference: PdfReference): PdfObject =
    runCatching { resolve(reference) }.getOrNull() ?: PdfNull

internal fun PdfDocument.read(value: PdfObject?): PdfObject = when (value) {
    null -> PdfNull
    is PdfReference -> read(value)
    else -> value
}
