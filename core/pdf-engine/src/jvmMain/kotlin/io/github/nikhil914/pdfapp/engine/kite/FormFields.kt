package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfString

/** The tree of form fields of a document, down to the widgets that show them on pages. */
@OptIn(KiteRawApi::class)
internal class FormFields(private val document: PdfDocument) {
    class Node(val reference: PdfReference, val dictionary: PdfDictionary, val parent: Node?) {
        val kids = ArrayList<Node>()
        val name: String? get() = (dictionary["T"] as? PdfString)?.asText()
    }

    val form: PdfDictionary? = document.read(document.catalog["AcroForm"]) as? PdfDictionary
    val roots = ArrayList<Node>()
    private val nodes = HashMap<Long, Node>()

    init {
        val fields = form?.let { document.read(it["Fields"]) } as? PdfArray
        for (field in fields.orEmpty()) (field as? PdfReference)?.let { add(it, null) }
    }

    fun node(reference: PdfReference): Node? = nodes[reference.objectNumber]

    /** The given widgets with every field above them. */
    fun withAncestors(widgets: Collection<PdfReference>): Set<Long> {
        val result = HashSet<Long>()
        for (widget in widgets) {
            var node = nodes[widget.objectNumber]
            while (node != null && result.add(node.reference.objectNumber)) node = node.parent
        }
        return result
    }

    /** Fields left with nothing to show once [widgets] are gone, the widgets included. */
    fun emptiedBy(widgets: Set<Long>): Set<Long> {
        val result = HashSet<Long>()
        fun visit(node: Node): Boolean {
            val kidsGone = node.kids.map(::visit)
            val gone = node.reference.objectNumber in widgets || (kidsGone.isNotEmpty() && kidsGone.all { it })
            if (gone) result += node.reference.objectNumber
            return gone
        }
        roots.forEach(::visit)
        return result
    }

    private fun add(reference: PdfReference, parent: Node?) {
        val dictionary = document.read(reference) as? PdfDictionary ?: return
        if (reference.objectNumber in nodes) return
        val node = Node(reference, dictionary, parent)
        nodes[reference.objectNumber] = node
        if (parent == null) roots += node else parent.kids += node
        for (kid in (document.read(dictionary["Kids"]) as? PdfArray).orEmpty()) (kid as? PdfReference)?.let { add(it, node) }
    }
}

/** Removes the kids of a field whose object numbers do not pass [keep]. */
internal fun PdfDictionary.withKids(document: PdfDocument, keep: (Long) -> Boolean): PdfDictionary {
    val kids = document.read(this["Kids"]) as? PdfArray ?: return this
    return with("Kids", PdfArray(kids.filter { it !is PdfReference || keep(it.objectNumber) }))
}
