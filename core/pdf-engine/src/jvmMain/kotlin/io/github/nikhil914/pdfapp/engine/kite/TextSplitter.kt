@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.content.ContentStreamParser
import io.github.yuroyami.kitepdf.writer.ContentStreamWriter
import io.github.yuroyami.kitepdf.content.Operation
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.filters.FilterChain
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.core.parser.PdfString
import io.github.yuroyami.kitepdf.writer.PdfEditor

/**
 * [split] rewrites text so that every letter is shown by an operator of its own. The page looks the same.
 * KitePDF redacts whole text operators, and one operator often holds a whole line, so without this
 * redacting a name would take the rest of its line along.
 */
internal class TextSplitter(private val document: PdfDocument, private val editor: PdfEditor) {
    private val done = HashSet<PdfReference>()

    fun split(page: PdfPage) = rewrite(page, ::split)

    /** Puts text operators that follow each other back together, as readers find words by them. */
    fun join(page: PdfPage) = rewrite(page) { operations, _ -> join(operations) }

    private fun rewrite(page: PdfPage, change: (List<Operation>, PdfDictionary?) -> List<Operation>) {
        editor.editPageContent(page) { change(it, page.resources) }
        rewriteForms(page.resources, page.resources, change)
    }

    /** True when the page draws a picture anywhere, also inside its forms. */
    fun hasImages(page: PdfPage): Boolean =
        page.contentBytes.toString(Charsets.ISO_8859_1).contains(INLINE_IMAGE) || hasImages(page.resources, HashSet())

    private fun hasImages(resources: PdfDictionary?, seen: MutableSet<PdfReference>): Boolean =
        xobjects(resources).any { (reference, stream) ->
            stream.dict.getName("Subtype") == "Image" ||
                (seen.add(reference) && hasImages(stream.dict.getDict("Resources", document), seen))
        }

    private fun rewriteForms(
        resources: PdfDictionary?,
        inherited: PdfDictionary?,
        change: (List<Operation>, PdfDictionary?) -> List<Operation>,
    ) {
        for ((reference, stream) in xobjects(resources)) {
            if (stream.dict.getName("Subtype") != "Form" || !done.add(reference)) continue
            val own = stream.dict.getDict("Resources", document) ?: inherited
            val content = runCatching { FilterChain.decode(stream) }.getOrNull() ?: continue
            val body = ContentStreamWriter.serialize(change(ContentStreamParser.parse(content), own))
            val dictionary = stream.dict.map - FILTER_KEYS + ("Length" to PdfInt(body.size.toLong()))
            editor.updateObject(reference, PdfStream(PdfDictionary(dictionary), body))
            rewriteForms(own, own, change)
        }
    }

    private fun xobjects(resources: PdfDictionary?): List<Pair<PdfReference, PdfStream>> =
        resources?.getDict("XObject", document)?.map?.values.orEmpty().mapNotNull { entry ->
            val reference = entry as? PdfReference ?: return@mapNotNull null
            (document.resolve(reference) as? PdfStream)?.let { reference to it }
        }

    private fun split(operations: List<Operation>, resources: PdfDictionary?): List<Operation> {
        val fonts = resources?.getDict("Font", document)
        val sizes = HashMap<String, Int?>()
        val saved = ArrayDeque<Int?>()
        // Bytes per letter in the current font; null when that is not known, and text then stays whole.
        var size: Int? = null
        val out = ArrayList<Operation>(operations.size)
        fun show(text: PdfString) {
            val step = size
            if (step == null || text.bytes.size <= step || text.bytes.size % step != 0) {
                out += Operation("Tj", listOf(text))
            } else {
                for (at in text.bytes.indices step step) out += Operation("Tj", listOf(PdfString(text.bytes.copyOfRange(at, at + step))))
            }
        }
        for (operation in operations) {
            val operands = operation.operands
            when (operation.operator) {
                "q" -> saved.addLast(size)
                "Q" -> if (saved.isNotEmpty()) size = saved.removeLast()
                "Tf" -> size = (operands.firstOrNull() as? PdfName)?.value?.let { name ->
                    sizes.getOrPut(name) { fonts?.getDict(name, document)?.let(::bytesPerLetter) }
                }
                "gs" -> if (setsFont(resources, operands)) size = null
            }
            val last = operands.lastOrNull()
            when {
                operation.inlineImage != null -> out += operation
                operation.operator == "Tj" && last is PdfString -> show(last)
                operation.operator == "'" && last is PdfString -> {
                    out += Operation("T*", emptyList())
                    show(last)
                }
                operation.operator == "\"" && last is PdfString && operands.size == 3 -> {
                    out += Operation("Tw", listOf(operands[0]))
                    out += Operation("Tc", listOf(operands[1]))
                    out += Operation("T*", emptyList())
                    show(last)
                }
                operation.operator == "TJ" && last is PdfArray -> for (item in last) {
                    if (item is PdfString) show(item) else out += Operation("TJ", listOf(PdfArray(listOf(item))))
                }
                else -> out += operation
            }
        }
        return out
    }

    private fun join(operations: List<Operation>): List<Operation> {
        val out = ArrayList<Operation>()
        val run = ArrayList<PdfObject>()
        fun flush() {
            if (run.isEmpty()) return
            out += if (run.size == 1 && run[0] is PdfString) Operation("Tj", run.toList()) else Operation("TJ", listOf(PdfArray(run.toList())))
            run.clear()
        }
        for (operation in operations) {
            val shown = operation.operands.lastOrNull()
            val items = when {
                operation.operator == "Tj" && shown is PdfString -> listOf(shown)
                operation.operator == "TJ" && shown is PdfArray -> shown.items
                else -> {
                    flush()
                    out += operation
                    continue
                }
            }
            for (item in items) {
                val last = run.lastOrNull()
                if (item is PdfString && last is PdfString) run[run.lastIndex] = PdfString(last.bytes + item.bytes) else run += item
            }
        }
        flush()
        return out
    }

    private fun setsFont(resources: PdfDictionary?, operands: List<Any>): Boolean {
        val name = (operands.firstOrNull() as? PdfName)?.value ?: return false
        return resources?.getDict("ExtGState", document)?.getDict(name, document)?.get("Font") != null
    }

    private fun bytesPerLetter(font: PdfDictionary): Int? {
        if (font.getName("Subtype") != "Type0") return 1
        return when (val encoding = font["Encoding"]?.resolve(document)) {
            is PdfName -> if (encoding.value.startsWith("Identity") || "UCS2" in encoding.value) 2 else null
            is PdfStream -> {
                val map = runCatching { FilterChain.decode(encoding).toString(Charsets.ISO_8859_1) }.getOrNull() ?: return null
                val codes = CODE_SPACES.findAll(map).flatMap { HEX.findAll(it.groupValues[1]) }.map { it.groupValues[1].length }.toSet()
                codes.singleOrNull()?.takeIf { it % 2 == 0 }?.let { it / 2 }
            }
            else -> null
        }
    }

    private companion object {
        val FILTER_KEYS = setOf("Filter", "DecodeParms", "Length")
        val INLINE_IMAGE = Regex("""\bBI\s""")
        val CODE_SPACES = Regex("""begincodespacerange(.*?)endcodespacerange""", RegexOption.DOT_MATCHES_ALL)
        val HEX = Regex("""<\s*([0-9A-Fa-f]+)\s*>""")
    }
}
