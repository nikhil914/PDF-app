@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.writer.PdfEditor

internal fun hasScripts(document: PdfDocument): Boolean =
    document.documentJavaScripts.isNotEmpty() || reachable(document).any { (_, value) -> value.anyDictionary(::isScript) }

/** Takes out everything a reader does not see: information, metadata, attachments, thumbnails and scripts. */
internal fun stripHiddenData(document: PdfDocument, editor: PdfEditor) {
    val cleaner = Cleaner(document)
    for ((reference, value) in reachable(document)) {
        val cleaned = cleaner.clean(value)
        if (cleaned !== value) editor.updateObject(reference, cleaned)
    }
    editor.setTrailerEntry("Info", editor.addObject(PdfDictionary(emptyMap())))
}

private class Cleaner(private val document: PdfDocument) {
    fun clean(value: PdfObject): PdfObject = when (value) {
        is PdfDictionary -> clean(value)
        is PdfStream -> clean(value.dict).let { if (it === value.dict) value else value.copy(dict = it) }
        is PdfArray -> {
            val items = value.items.filterNot(::isAttachment).map(::clean)
            if (items.size == value.items.size && items.indices.all { items[it] === value.items[it] }) value else PdfArray(items)
        }
        else -> value
    }

    private fun clean(dictionary: PdfDictionary): PdfDictionary {
        val out = LinkedHashMap<String, PdfObject>()
        var changed = false
        for ((key, value) in dictionary.map) {
            if (key in HIDDEN_KEYS || (key in ACTION_KEYS && (value.resolve(document) as? PdfDictionary)?.let(::isScript) == true)) {
                changed = true
                continue
            }
            val cleaned = clean(value)
            if (cleaned !== value) changed = true
            out[key] = cleaned
        }
        return if (changed) PdfDictionary(out) else dictionary
    }

    /** A paper clip on the page that holds a file. */
    private fun isAttachment(item: PdfObject): Boolean =
        (item.resolve(document) as? PdfDictionary)?.getName("Subtype") == "FileAttachment"
}

private fun isScript(dictionary: PdfDictionary): Boolean = dictionary.getName("S") == "JavaScript" || dictionary["JS"] != null

private fun PdfObject.anyDictionary(matches: (PdfDictionary) -> Boolean): Boolean = when (this) {
    is PdfDictionary -> matches(this) || map.values.any { it.anyDictionary(matches) }
    is PdfStream -> dict.anyDictionary(matches)
    is PdfArray -> items.any { it.anyDictionary(matches) }
    else -> false
}

private fun reachable(document: PdfDocument): Map<PdfReference, PdfObject> {
    val found = LinkedHashMap<PdfReference, PdfObject>()
    val queue = ArrayDeque<PdfObject>()
    document.trailer["Root"]?.let(queue::add)
    while (queue.isNotEmpty()) {
        when (val next = queue.removeFirst()) {
            is PdfReference -> if (next !in found) {
                val value = document.resolve(next) ?: continue
                found[next] = value
                queue.add(value)
            }
            is PdfDictionary -> queue.addAll(next.map.values)
            is PdfStream -> queue.addAll(next.dict.map.values)
            is PdfArray -> queue.addAll(next.items)
            else -> Unit
        }
    }
    return found
}

private val HIDDEN_KEYS = setOf("Metadata", "PieceInfo", "LastModified", "Thumb", "EmbeddedFiles", "JavaScript", "AF", "Collection", "AA", "SpiderInfo")
private val ACTION_KEYS = setOf("A", "OpenAction", "Next", "PA")
