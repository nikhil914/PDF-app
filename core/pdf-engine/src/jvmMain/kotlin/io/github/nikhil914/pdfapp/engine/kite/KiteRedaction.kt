@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.RedactedFile
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfOutline
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.content.ContentStreamParser
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.text.PdfTextLine
import io.github.yuroyami.kitepdf.writer.PdfEditor
import io.github.yuroyami.kitepdf.writer.RedactImages

internal fun redactDocument(
    document: PdfDocument,
    areas: List<RedactionArea>,
    reopen: (ByteArray) -> PdfDocument,
    edit: (PdfDocument) -> PdfEditor,
): RedactedFile {
    require(areas.isNotEmpty()) { "nothing to redact" }
    val editor = edit(document)
    val byPage = areas.groupBy({ it.page }, { it.rect.toKite().normalized() })
    val removed = byPage.flatMapTo(LinkedHashSet()) { (index, rects) -> document.page(index).textIn(rects) }
    val splitter = TextSplitter(document, editor)
    for ((index, onPage) in areas.groupBy { it.page }) {
        val page = document.page(index)
        splitter.split(page)
        // A font may claim more height than its letters use, which would take the lines above and
        // below along. Pixels have no such slack, so pages with pictures use the whole area.
        val pictures = splitter.hasImages(page)
        val rects = onPage.map { area ->
            val rect = area.rect.toKite().normalized()
            val inset = if (area.line && !pictures) rect.height * LINE_INSET else 0.0
            rect.copy(bottom = rect.bottom + inset, top = rect.top - inset)
        }
        editor.redactRegions(page, rects, RedactImages.Pixels)
        editor.stampPage(page) {
            setFillGray(0.0)
            for (rect in byPage.getValue(index)) rectangle(rect.left, rect.bottom, rect.width, rect.height).fill()
        }
    }
    val split = reopen(editor.saveRewritten())
    val joining = edit(split)
    dropUndrawnPictures(split, joining)
    TextSplitter(split, joining).run { byPage.keys.forEach { join(split.page(it)) } }
    val bytes = joining.saveRewritten()

    val result = reopen(bytes)
    if (byPage.any { (index, rects) -> result.page(index).textIn(rects).isNotEmpty() }) {
        throw PdfSecurityException(PdfSecurityException.Reason.RedactionIncomplete)
    }
    return RedactedFile(bytes, leftovers(result, removed.filter { it.length >= MIN_PHRASE }))
}

/**
 * Pages often list pictures they never draw. The original of a redacted picture would stay in the file
 * through such a list, so every page gets a list of only what it draws.
 */
private fun dropUndrawnPictures(document: PdfDocument, editor: PdfEditor) {
    val parents = HashSet<PdfReference>()
    for (page in document.pages) {
        val reference = page.reference ?: continue
        val dictionary = document.resolve(reference) as? PdfDictionary ?: continue
        val resources = page.resources ?: continue
        val listed = resources.getDict("XObject", document)
        val drawn = ContentStreamParser.parse(page.contentBytes).filter { it.operator == "Do" }.mapNotNullTo(HashSet()) {
            (it.operands.firstOrNull() as? PdfName)?.value
        }
        val borrowed = listed?.map?.values.orEmpty().any { entry ->
            // A form without resources of its own draws from the page's list.
            val stream = entry.resolve(document) as? PdfStream
            stream?.dict?.getName("Subtype") == "Form" && stream.dict["Resources"] == null
        }
        val kept = if (listed == null || borrowed) resources else {
            PdfDictionary(resources.map + ("XObject" to PdfDictionary(listed.map.filterKeys { it in drawn })))
        }
        editor.updateObject(reference, PdfDictionary(dictionary.map + ("Resources" to kept)))
        var parent = dictionary["Parent"] as? PdfReference
        while (parent != null && parents.add(parent)) {
            val node = document.resolve(parent) as? PdfDictionary ?: break
            if (node["Resources"] != null) editor.updateObject(parent, PdfDictionary(node.map - "Resources"))
            parent = node["Parent"] as? PdfReference
        }
    }
}

/** The text of each line as far as it lies in [areas]. */
private fun PdfPage.textIn(areas: List<KiteRectangle>): List<String> =
    structuredText.blocks.flatMap { it.lines }.flatMap { line -> areas.map { line.within(it) } }.filter { it.isNotBlank() }

private fun PdfTextLine.within(area: KiteRectangle): String = buildString {
    var end: Double? = null
    for (span in spans) {
        val box = span.bounds.normalized()
        val middle = (box.bottom + box.top) / 2
        val edges = span.charEdgePoints
        for (index in span.text.indices) {
            val from: Pair<Double, Double>
            val to: Pair<Double, Double>
            if (edges != null && edges.size == span.text.length + 1) {
                from = edges[index]
                to = edges[index + 1]
            } else {
                val step = box.width / span.text.length
                from = box.left + step * index to middle
                to = box.left + step * (index + 1) to middle
            }
            val x = (from.first + to.first) / 2
            // Edges lie on the baseline; a letter's body is above it.
            val y = if (from.second == to.second) maxOf((from.second + middle) / 2, box.bottom) else (from.second + to.second) / 2
            if (x !in area.left..area.right || y !in area.bottom..area.top) continue
            val gap = end?.let { from.first - it } ?: 0.0
            if (gap > span.fontSize * WORD_GAP && isNotEmpty() && !last().isWhitespace()) append(' ')
            append(span.text[index])
            end = to.first
        }
    }
}.trim()

private fun leftovers(document: PdfDocument, phrases: List<String>): List<RedactionLeftover> {
    if (phrases.isEmpty()) return emptyList()
    val wanted = phrases.map { it to it.squeezed() }
    fun findIn(text: String): List<String> = text.squeezed().let { all -> wanted.filter { it.second in all }.map { it.first } }
    fun titles(nodes: List<PdfOutline>): List<String> = nodes.flatMap { listOf(it.title) + titles(it.children) }

    return buildList {
        for (page in document.pages) findIn(page.structuredText.plainText).forEach { add(RedactionLeftover.Page(page.index, it)) }
        for (title in titles(document.bookmarks)) if (findIn(title).isNotEmpty()) add(RedactionLeftover.Bookmark(title))
        val info = document.info
        val properties = mapOf("Title" to info.title, "Author" to info.author, "Subject" to info.subject, "Keywords" to info.keywords) + info.custom
        for ((name, value) in properties) findIn(value.orEmpty()).forEach { add(RedactionLeftover.Property(name, it)) }
        if (none { it is RedactionLeftover.Property }) {
            findIn(document.xmpMetadataXml.orEmpty()).forEach { add(RedactionLeftover.Property("Metadata", it)) }
        }
        for (field in document.formFields) findIn(field.value.orEmpty()).forEach { add(RedactionLeftover.Field(field.fullyQualifiedName, it)) }
    }
}

private fun String.squeezed(): String = lowercase().split(SPACES).filter { it.isNotEmpty() }.joinToString(" ")

private val SPACES = Regex("""\s+""")
private const val WORD_GAP = 0.2
private const val MIN_PHRASE = 3
private const val LINE_INSET = 0.15
