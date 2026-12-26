package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PlannedPage
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.yuroyami.kitepdf.PdfDestination
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfOutline
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfNull
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfString
import io.github.yuroyami.kitepdf.writer.PdfEditor
import io.github.yuroyami.kitepdf.writer.PdfOutlineItem
import io.github.yuroyami.kitepdf.writer.PdfPageLabel

/** Turns a [PagePlan] into the page tree of [base]. Used once. */
@OptIn(KiteRawApi::class)
internal class PageArranger(
    private val base: PdfDocument,
    /** Whether [base] is the open document, or only an empty file to put pages in. */
    private val hasOpenDocument: Boolean,
    private val others: Map<SourceId, PdfDocument>,
    private val pictures: Map<SourceId, ByteArray>,
) {
    private val editor: PdfEditor = base.editor()
    private val baseFields = FormFields(base)
    private val newFields = ArrayList<PdfReference>()
    private val fieldNames = baseFields.roots.mapNotNullTo(HashSet()) { it.name }
    private val contentCopiers = HashMap<SourceId, ObjectCopier>()
    private val formSources = LinkedHashMap<SourceId, FormFields>()

    fun write(plan: PagePlan): ByteArray {
        val references = arrayOfNulls<PdfReference>(plan.size)
        for ((source, positions) in plan.pages.indices.groupBy { (plan.pages[it].origin as? PageOrigin.FromFile)?.source }) {
            if (source == null) {
                for (position in positions) references[position] = addNewPage(plan.pages[position])
            } else {
                placeFilePages(source, positions, plan, references)
            }
        }

        val kept = plan.toPageMap().slots.mapNotNullTo(HashSet()) { (it as? PageMap.Slot.Original)?.index }
        val removed = base.pages.filter { it.index !in kept }
        // Usage rights are tied to the exact bytes of the old file.
        if ("Perms" in catalog) setCatalogEntry("Perms", null)
        writeForm(removed)
        writeLayers()
        // The table of contents and the labels are checked against the new order.
        editor.setPageOrder(references.map { it!! })
        writeOutline(plan, pagesRemoved = removed.isNotEmpty() || !hasOpenDocument)
        writeLabels(plan)
        return editor.saveRewritten(useObjectStreams = true)
    }

    private fun document(source: SourceId): PdfDocument =
        if (source == SourceId.Open) base else others.getValue(source)

    /**
     * The first use of a page of the open document is that page itself. Every other use is a copy,
     * made in rounds in which each page appears once, so that links between copied pages can be kept.
     */
    private fun placeFilePages(source: SourceId, positions: List<Int>, plan: PagePlan, references: Array<PdfReference?>) {
        val rounds = ArrayList<ArrayList<Int>>()
        val uses = HashMap<Int, Int>()
        for (position in positions) {
            val index = (plan.pages[position].origin as PageOrigin.FromFile).index
            val round = uses.getOrElse(index) { 0 }
            uses[index] = round + 1
            if (round == rounds.size) rounds += ArrayList<Int>()
            rounds[round] += position
        }
        rounds.forEachIndexed { round, places ->
            if (source == SourceId.Open && round == 0) {
                for (position in places) references[position] = keepPage(plan.pages[position])
            } else {
                copyPages(source, places.map { plan.pages[it] }).forEachIndexed { i, reference -> references[places[i]] = reference }
            }
        }
    }

    private fun keepPage(planned: PlannedPage): PdfReference {
        val page = base.pages[(planned.origin as PageOrigin.FromFile).index]
        val reference = page.requireReference()
        if (planned.quarterTurns != 0 || !planned.crop.isEmpty) {
            editor.updateObject(reference, PdfDictionary(base.completePage(page).also { it.adjust(page, planned) }))
        }
        return reference
    }

    private fun copyPages(source: SourceId, planned: List<PlannedPage>): List<PdfReference> {
        val document = document(source)
        val foreign = source != SourceId.Open
        val content = if (foreign) contentCopiers.getOrPut(source) { ObjectCopier.forContent(document, editor) } else null
        val fields = if (foreign) formSources.getOrPut(source) { FormFields(document) } else baseFields
        val pages = planned.map { document.pages[(it.origin as PageOrigin.FromFile).index] }

        val annotations = pages.flatMap { it.annotationItems(document) }.filterIsInstance<PdfReference>()
        val annotationNumbers = annotations.mapTo(HashSet()) { it.objectNumber }
        val keptFields = fields.withAncestors(annotations)
        val roots = fields.roots.filter { it.reference.objectNumber in keptFields }
        val names = roots.associate { it.reference.objectNumber to it.name?.let(::freeFieldName) }

        val copier = ObjectCopier(
            document,
            editor,
            owns = { it.objectNumber in annotationNumbers || it.objectNumber in keptFields },
            other = { content?.copy(it) ?: it },
            rewrite = { reference, value ->
                if (value !is PdfDictionary) return@ObjectCopier value
                var result: PdfDictionary = value
                if (reference.objectNumber in keptFields) {
                    result = result.withKids(document) { it in keptFields }
                    names[reference.objectNumber]?.let { result = result.with("T", textString(it)) }
                    // A signature covers the file it was made in, so a copy of it could only be invalid.
                    if (result.getName("FT") == "Sig") result = result.with("V", null)
                }
                if (reference.objectNumber in annotationNumbers) result.asCopiedAnnotation(document) else result
            },
        )
        val references = pages.map { page -> editor.allocateReference().also { copier.replace(page.requireReference(), it) } }
        pages.forEachIndexed { i, page ->
            val entries = document.completePage(page)
            // These lead into structures of the source that are not copied.
            entries -= listOf("StructParents", "B", "Tabs")
            val items = page.annotationItems(document)
            if (items.isEmpty()) {
                entries -= "Annots"
            } else {
                entries["Annots"] = PdfArray(items.map { (it as? PdfDictionary)?.asCopiedAnnotation(document) ?: it })
            }
            entries.adjust(page, planned[i])
            editor.updateObject(references[i], copier.copy(PdfDictionary(entries)))
        }
        for (root in roots) (copier.copy(root.reference) as? PdfReference)?.let(newFields::add)
        return references
    }

    private fun PdfPage.annotationItems(document: PdfDocument): List<PdfObject> {
        val page = document.read(requireReference()) as? PdfDictionary
        return (document.read(page?.get("Annots")) as? PdfArray)?.items.orEmpty()
    }

    /** Named destinations stay behind with their document, so links are pointed at the page itself. */
    private fun PdfDictionary.asCopiedAnnotation(document: PdfDocument): PdfDictionary {
        var result = with("StructParent", null)
        explicit(document, this["Dest"])?.let { result = result.with("Dest", it) }
        val action = document.read(this["A"]) as? PdfDictionary
        if (action?.getName("S") == "GoTo") {
            explicit(document, action["D"])?.let { result = result.with("A", action.with("D", it)) }
        }
        return result
    }

    private fun explicit(document: PdfDocument, raw: PdfObject?): PdfArray? {
        if (raw == null || document.read(raw) is PdfArray) return null
        val destination = runCatching { document.resolveDestination(raw) }.getOrNull() ?: return null
        val page = destination.pageIndex?.let { document.pages.getOrNull(it)?.reference } ?: return null
        val top = destination.top
        return if (top == null) {
            PdfArray(listOf(page, PdfName("Fit")))
        } else {
            PdfArray(listOf(page, PdfName("XYZ"), PdfNull, PdfReal(top), PdfNull))
        }
    }

    private fun LinkedHashMap<String, PdfObject>.adjust(page: PdfPage, planned: PlannedPage) {
        if (planned.quarterTurns != 0) {
            this["Rotate"] = PdfInt(((page.rotationNormalized + 90 * planned.quarterTurns) % 360).toLong())
        }
        if (!planned.crop.isEmpty) {
            val geometry = page.geometry
            val size = geometry.displaySize
            val crop = planned.crop
            val visible = ViewRect(crop.left, crop.top, size.width - crop.right, size.height - crop.bottom)
            this["CropBox"] = CoordinateMapper(geometry, 1f).toPdf(visible).toPdfArray()
            // A trim or art box outside the visible area would be invalid.
            this -= listOf("TrimBox", "ArtBox", "BleedBox")
        }
    }

    private fun addNewPage(planned: PlannedPage): PdfReference {
        val size = planned.size
        val entries = linkedMapOf<String, PdfObject>(
            "Type" to PdfName("Page"),
            "MediaBox" to numbers(0.0, 0.0, size.width.toDouble(), size.height.toDouble()),
            "Resources" to PdfDictionary(emptyMap()),
        )
        when (val origin = planned.origin) {
            is PageOrigin.Blank -> entries["Contents"] = editor.addFlateStream(pattern(origin.pattern, size).encodeToByteArray())
            is PageOrigin.Picture -> {
                val drawing = picturePage(pictures.getValue(origin.source), size)
                val copied = ObjectCopier.forContent(drawing, editor)
                val page = drawing.completePage(drawing.pages.single())
                entries["Contents"] = copied.copy(page.getValue("Contents"))
                entries["Resources"] = copied.copy(page.getValue("Resources"))
            }
            is PageOrigin.FromFile -> error("not a new page")
        }
        if (planned.quarterTurns != 0) entries["Rotate"] = PdfInt(90L * planned.quarterTurns)
        val crop = planned.crop
        if (!crop.isEmpty) {
            entries["CropBox"] = numbers(
                crop.left.toDouble(),
                crop.bottom.toDouble(),
                (size.width - crop.right).toDouble(),
                (size.height - crop.top).toDouble(),
            )
        }
        return editor.addObject(PdfDictionary(entries))
    }

    private fun pattern(pattern: PagePattern, size: PdfPageSize): String = buildString {
        val step = when (pattern) {
            PagePattern.Blank -> return@buildString
            PagePattern.Lined -> LINE_STEP
            PagePattern.Grid -> GRID_STEP
        }
        append("0.75 0.8 0.86 RG 0.5 w\n")
        var y = size.height - step
        while (y > 0) {
            append("0 $y m ${size.width} $y l S\n")
            y -= step
        }
        if (pattern == PagePattern.Grid) {
            var x = step
            while (x < size.width) {
                append("$x 0 m $x ${size.height} l S\n")
                x += step
            }
        }
    }

    private fun freeFieldName(name: String): String {
        var free = name
        var copy = 2
        while (!fieldNames.add(free)) free = "${name}_${copy++}"
        return free
    }

    private fun writeForm(removed: List<PdfPage>) {
        val removedWidgets = removed.flatMap { it.annotationItems(base) }.filterIsInstance<PdfReference>().mapTo(HashSet()) { it.objectNumber }
        val gone = baseFields.emptiedBy(removedWidgets)
        if (gone.isEmpty() && newFields.isEmpty()) return
        fun prune(node: FormFields.Node) {
            if (node.kids.any { it.reference.objectNumber in gone }) {
                editor.updateObject(node.reference, node.dictionary.withKids(base) { it !in gone })
            }
            node.kids.filter { it.reference.objectNumber !in gone }.forEach(::prune)
        }
        val keptRoots = baseFields.roots.filter { it.reference.objectNumber !in gone }
        keptRoots.forEach(::prune)

        val fields = PdfArray(keptRoots.map { it.reference } + newFields)
        var form = (baseFields.form ?: PdfDictionary(emptyMap())).with("Fields", fields)
        // The XML copy of the form would still describe the old pages.
        form = form.with("XFA", null)
        val calculated = (base.read(form["CO"]) as? PdfArray)?.filter { it !is PdfReference || it.objectNumber !in gone }
        if (calculated != null) form = form.with("CO", PdfArray(calculated))
        for ((source, tree) in formSources) {
            val other = tree.form ?: continue
            val copier = contentCopiers.getValue(source)
            for (key in listOf("DA", "Q", "NeedAppearances")) {
                if (key !in form) other[key]?.let { form = form.with(key, copier.copy(it)) }
            }
            form = form.with("DR", mergedResources(form["DR"], copier.copy(document(source).read(other["DR"]))))
        }
        setCatalogEntry("AcroForm", editor.addObject(form))
    }

    /** Adds the fonts and other resources of [added] that [current] has no entry for. */
    private fun mergedResources(current: PdfObject?, added: PdfObject): PdfObject? {
        if (added !is PdfDictionary) return current
        val result = LinkedHashMap((base.read(current) as? PdfDictionary)?.map.orEmpty())
        for ((category, entries) in added) {
            val mine = base.read(result[category]) as? PdfDictionary
            result[category] = if (mine != null && entries is PdfDictionary) PdfDictionary(entries.map + mine.map) else result[category] ?: entries
        }
        return PdfDictionary(result)
    }

    /** Keeps layers that are hidden in a merged file hidden. */
    private fun writeLayers() {
        val layers = ArrayList<PdfObject>()
        val hidden = ArrayList<PdfObject>()
        for ((source, copier) in contentCopiers) {
            val document = document(source)
            val properties = document.read(document.catalog["OCProperties"]) as? PdfDictionary ?: continue
            val default = document.read(properties["D"]) as? PdfDictionary
            fun listed(key: String, owner: PdfDictionary?) =
                (document.read(owner?.get(key)) as? PdfArray).orEmpty().filterIsInstance<PdfReference>()
            val all = listed("OCGs", properties)
            val on = listed("ON", default)
            val off = if (default?.getName("BaseState") == "OFF") all - on.toSet() else listed("OFF", default)
            layers += all.mapNotNull(copier::copyOf)
            hidden += off.mapNotNull(copier::copyOf)
        }
        if (layers.isEmpty()) return
        val mine = base.read(catalog["OCProperties"]) as? PdfDictionary ?: PdfDictionary(emptyMap())
        val default = base.read(mine["D"]) as? PdfDictionary ?: PdfDictionary(emptyMap())
        fun PdfDictionary.plus(key: String, added: List<PdfObject>) = with(key, PdfArray((base.read(get(key)) as? PdfArray).orEmpty() + added))
        val visible = if (default.getName("BaseState") == "OFF") layers - hidden.toSet() else emptyList()
        setCatalogEntry(
            "OCProperties",
            mine.plus("OCGs", layers).with("D", default.plus("OFF", hidden).plus("ON", visible).plus("Order", layers)),
        )
    }

    private fun writeOutline(plan: PagePlan, pagesRemoved: Boolean) {
        val outlines = (listOf(SourceId.Open).filter { hasOpenDocument } + others.keys).associateWith { document(it).bookmarks }
        val merged = others.keys.any { outlines[it].orEmpty().isNotEmpty() }
        if (!pagesRemoved && !merged) return
        val places = HashMap<PageOrigin, Int>()
        plan.pages.forEachIndexed { position, page -> if (page.origin !in places) places[page.origin] = position }
        val items = outlines
            .filterKeys { source -> plan.pages.any { (it.origin as? PageOrigin.FromFile)?.source == source } }
            .flatMap { (source, nodes) -> nodes.mapNotNull { outlineItem(it, source, places) } }
        if (items.isEmpty()) setCatalogEntry("Outlines", null) else editor.setOutline(items)
    }

    /** Null for an entry whose page is gone and that has nothing left below it. */
    private fun outlineItem(node: PdfOutline, source: SourceId, places: Map<PageOrigin, Int>): PdfOutlineItem? {
        val destination = node.rawDestination?.let { runCatching { document(source).resolveDestination(it) }.getOrNull() }
        val page = destination?.pageIndex?.let { places[PageOrigin.FromFile(source, it)] }
        val children = node.children.mapNotNull { outlineItem(it, source, places) }
        if (page == null && children.isEmpty()) return null
        return PdfOutlineItem(node.title, page, destination?.top.takeIf { page != null }, children = children, open = node.isOpen)
    }

    /** Page labels belong to positions, so each kept page has its own written out again. */
    private fun writeLabels(plan: PagePlan) {
        if (!hasOpenDocument || "PageLabels" !in catalog) return
        val unchanged = plan.toPageMap() == PageMap.identity(base.pages.size)
        if (unchanged) return
        editor.setPageLabels(
            plan.pages.mapIndexed { position, page ->
                val origin = page.origin as? PageOrigin.FromFile
                val label = if (origin?.source == SourceId.Open) base.pages[origin.index].label else "${position + 1}"
                PdfPageLabel(position, style = null, prefix = label)
            },
        )
    }

    private var catalog: PdfDictionary = base.catalog

    private fun setCatalogEntry(key: String, value: PdfObject?) {
        catalog = catalog.with(key, value)
        editor.updateObject(base.trailer.getRef("Root")!!, catalog)
    }

    private companion object {
        const val LINE_STEP = 24f
        const val GRID_STEP = 18f
    }
}

private val PdfDestination.top: Double?
    get() = when (val view = view) {
        is PdfDestination.ViewFit.XYZ -> view.top
        is PdfDestination.ViewFit.FitH -> view.top
        is PdfDestination.ViewFit.FitBH -> view.top
        is PdfDestination.ViewFit.FitR -> view.top
        else -> null
    }

internal fun textString(text: String): PdfString =
    if (text.all { it in ' '..'~' }) {
        PdfString(text.encodeToByteArray())
    } else {
        PdfString(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE))
    }
