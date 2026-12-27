package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.HeaderSlot
import io.github.nikhil914.pdfapp.domain.MarkAlign
import io.github.nikhil914.pdfapp.domain.MarkStyle
import io.github.nikhil914.pdfapp.domain.MarkText
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfDate
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.engine.HiddenLine
import io.github.nikhil914.pdfapp.engine.MarkKind
import io.github.nikhil914.pdfapp.engine.PlacedMark
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.content.ContentStreamParser
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.core.parser.PdfString
import io.github.yuroyami.kitepdf.writer.ContentStreamBuilder
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import io.github.yuroyami.kitepdf.writer.PdfStreams
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Draws marks as form objects that the page calls from content streams of their own. The page's
 * own content is never rewritten, so taking a mark off again restores it exactly.
 */
@OptIn(KiteRawApi::class)
internal class PageMarker(private val document: PdfDocument) {
    private val editor by lazy { document.editor() }

    /** @param font for the text of [mark]; null when it has none */
    @OptIn(ExperimentalUuidApi::class)
    fun add(pages: List<PdfPage>, mark: PageMark, font: MarkFont?): ByteArray {
        val id = Uuid.random().toString()
        val picture = (mark as? PageMark.Picture)?.let { readPicture(it.image) }
        val drawings = PdfBuilder()
        pages.forEachIndexed { position, page ->
            val size = page.geometry.displaySize
            val content = drawings.newPageContent()
            content.draw(mark, picture, font, size, position, pages.size)
            drawings.addPage(size.width.toDouble(), size.height.toDouble(), content)
        }
        val drawn = PdfDocument.open(drawings.build())
        val copier = ObjectCopier.forContent(drawn, editor)
        val state = editor.addObject(alpha(mark.opacity))
        // The builder gives every page the same resources.
        val resources = (copier.copy(drawn.completePage(drawn.pages.first()).getValue("Resources")) as PdfDictionary)
            .with("ExtGState", dictionary(ALPHA to state))
        val sharedResources = editor.addObject(resources)
        val note = editor.addObject(describe(id, mark))
        pages.forEachIndexed { position, page ->
            val content = drawn.pages[position].contentBytes
            val form = editor.addObject(PdfStreams.flate(content, form(page.geometry, sharedResources, note)))
            place(page, form, behind = (mark as? PageMark.Watermark)?.behind == true)
        }
        return editor.saveRewritten(useObjectStreams = true)
    }

    /** Hidden text is written into the page itself, where every program looks for text. */
    suspend fun addHiddenText(pages: Map<Int, List<HiddenLine>>): ByteArray {
        val font = HiddenText.addFont(editor)
        for ((index, lines) in pages) {
            val page = document.pages[index]
            val entries = document.completePage(page)
            val name = entries.addResource("Font", "Hidden", font)
            val text = HiddenText.content(lines, name, page.geometry.displaySize.height)
            val matrix = page.geometry.shownToPage().items.joinToString(" ") { (it as PdfReal).value.toString() }
            val content = editor.addObject(PdfStreams.flate("q $matrix cm\n${text}Q\n".encodeToByteArray()))
            entries["Contents"] = PdfArray(guarded(page, entries) + content)
            editor.updateObject(page.requireReference(), PdfDictionary(entries))
        }
        return editor.saveRewritten(useObjectStreams = true)
    }

    fun list(): List<PlacedMark> {
        val found = LinkedHashMap<String, Pair<PdfDictionary, ArrayList<Int>>>()
        for (page in document.pages) {
            for ((_, note) in marksOn(page)) {
                val id = note.text("Id") ?: continue
                found.getOrPut(id) { note to ArrayList() }.second += page.index
            }
        }
        return found.mapNotNull { (id, entry) ->
            val (note, pages) = entry
            val kind = MarkKind.entries.find { it.name == note.getName("Kind") } ?: return@mapNotNull null
            PlacedMark(id, kind, pages.distinct(), if (kind == MarkKind.TextBox) note.textBox() else null)
        }
    }

    fun remove(ids: Set<String>): ByteArray {
        for (page in document.pages) {
            val names = marksOn(page).filterValues { it.text("Id") in ids }.keys
            if (names.isEmpty()) continue
            val entries = document.completePage(page)
            val contents = contentsOf(entries).filter { item ->
                val stream = document.read(item) as? PdfStream
                stream?.dict?.getName(CALL) !in names
            }
            // The last mark takes the guards around the page's own content with it.
            val callsLeft = contents.any { (document.read(it) as? PdfStream)?.dict?.getName(CALL) != null }
            entries["Contents"] = PdfArray(
                if (callsLeft) contents else contents.filter { (document.read(it) as? PdfStream)?.dict?.containsKey(GUARD) != true },
            )
            val resources = document.read(entries["Resources"]) as PdfDictionary
            val objects = document.read(resources["XObject"]) as PdfDictionary
            entries["Resources"] = resources.with("XObject", PdfDictionary(objects.map - names))
            editor.updateObject(page.requireReference(), PdfDictionary(entries))
        }
        return editor.saveRewritten(useObjectStreams = true)
    }

    private fun place(page: PdfPage, form: PdfReference, behind: Boolean) {
        val entries = document.completePage(page)
        val name = entries.addResource("XObject", "Mark", form)
        val call = editor.addObject(PdfStreams.raw("q /$name Do Q\n".encodeToByteArray(), mapOf(CALL to PdfName(name))))
        val inside = guarded(page, entries)
        entries["Contents"] = PdfArray(if (behind) listOf(call) + inside else inside + call)
        editor.updateObject(page.requireReference(), PdfDictionary(entries))
    }

    /** Lists [value] among the page's resources and returns the name it got. */
    private fun MutableMap<String, PdfObject>.addResource(kind: String, prefix: String, value: PdfReference): String {
        val resources = document.read(this["Resources"]) as? PdfDictionary ?: PdfDictionary(emptyMap())
        val listed = document.read(resources[kind]) as? PdfDictionary ?: PdfDictionary(emptyMap())
        val name = generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it !in listed }
        this["Resources"] = resources.with(kind, listed.with(name, value))
        return name
    }

    private fun guarded(page: PdfPage, entries: Map<String, PdfObject>): List<PdfObject> {
        val own = contentsOf(entries)
        val isGuarded = own.any { (document.read(it) as? PdfStream)?.dict?.containsKey(GUARD) == true }
        return if (isGuarded) own else guard(page, own)
    }

    /** Encloses the page's content so that whatever state it ends in, marks start from a clean one. */
    private fun guard(page: PdfPage, own: List<PdfObject>): List<PdfObject> {
        var depth = 0
        var lowest = 0
        for (operation in runCatching { ContentStreamParser.parse(page.contentBytes) }.getOrDefault(emptyList())) {
            if (operation.operator == "q") depth++
            if (operation.operator == "Q") lowest = minOf(lowest, --depth)
        }
        val open = 1 - lowest
        fun stream(text: String) = editor.addObject(PdfStreams.raw(text.encodeToByteArray(), mapOf(GUARD to PdfInt(1))))
        return listOf(stream("q ".repeat(open) + "\n")) + own + stream("\n" + "Q ".repeat(open + depth) + "\n")
    }

    private fun contentsOf(page: Map<String, PdfObject>): List<PdfObject> {
        val contents = page["Contents"] ?: return emptyList()
        val value = document.read(contents)
        return if (value is PdfArray) value.items else listOf(contents)
    }

    /** Descriptions of this app's marks on [page] by resource name. */
    private fun marksOn(page: PdfPage): Map<String, PdfDictionary> {
        val objects = document.read((page.resources ?: return emptyMap())["XObject"]) as? PdfDictionary ?: return emptyMap()
        val result = LinkedHashMap<String, PdfDictionary>()
        for ((name, value) in objects) {
            val form = document.read(value) as? PdfStream ?: continue
            val pieces = document.read(form.dict["PieceInfo"]) as? PdfDictionary ?: continue
            val app = document.read(pieces[APP]) as? PdfDictionary ?: continue
            result[name] = document.read(app["Private"]) as? PdfDictionary ?: continue
        }
        return result
    }

    private fun form(page: PageGeometry, resources: PdfReference, note: PdfReference): Map<String, PdfObject> {
        val size = page.displaySize
        val now = PdfString(PdfDate.format(currentTimeMillis()).encodeToByteArray())
        return linkedMapOf(
            "Type" to PdfName("XObject"),
            "Subtype" to PdfName("Form"),
            "BBox" to numbers(0.0, 0.0, size.width.toDouble(), size.height.toDouble()),
            "Matrix" to page.shownToPage(),
            "Resources" to resources,
            "LastModified" to now,
            "PieceInfo" to dictionary(APP to dictionary("LastModified" to now, "Private" to note)),
        )
    }

    private fun describe(id: String, mark: PageMark): PdfDictionary {
        val entries = linkedMapOf<String, PdfObject>("Id" to textString(id), "Kind" to PdfName(mark.kind.name))
        if (mark is PageMark.TextBox) {
            entries["Text"] = textString(mark.text)
            entries["Left"] = PdfReal(mark.left.toDouble())
            entries["Top"] = PdfReal(mark.top.toDouble())
            entries["Width"] = PdfReal(mark.width.toDouble())
            entries["Align"] = PdfName(mark.align.name)
            entries["Size"] = PdfReal(mark.style.size.toDouble())
            entries["Color"] = PdfInt(mark.style.color.toLong())
            entries["Opacity"] = PdfReal(mark.style.opacity.toDouble())
            entries["Bold"] = PdfInt(if (mark.style.bold) 1 else 0)
        }
        return PdfDictionary(entries)
    }

    private fun PdfDictionary.text(key: String): String? = (document.read(this[key]) as? PdfString)?.asText()

    private fun PdfDictionary.textBox(): PageMark.TextBox? {
        fun number(key: String) = getReal(key)?.toFloat()
        return PageMark.TextBox(
            text = text("Text") ?: return null,
            left = number("Left") ?: return null,
            top = number("Top") ?: return null,
            width = number("Width") ?: return null,
            style = MarkStyle(
                size = number("Size") ?: return null,
                color = getInt("Color")?.toInt() ?: 0,
                opacity = number("Opacity") ?: 1f,
                bold = getInt("Bold") == 1L,
            ),
            align = MarkAlign.entries.find { it.name == getName("Align") } ?: MarkAlign.Start,
        )
    }

    private fun alpha(opacity: Float): PdfDictionary {
        val value = PdfReal(opacity.coerceIn(0f, 1f).toDouble())
        return dictionary("Type" to PdfName("ExtGState"), "ca" to value, "CA" to value)
    }

    companion object {
        private const val APP = "PdfApp"
        private const val CALL = "PdfAppCall"
        private const val GUARD = "PdfAppGuard"
        private const val ALPHA = "Alpha"

        private val PageMark.kind: MarkKind
            get() = when (this) {
                is PageMark.Watermark -> MarkKind.Watermark
                is PageMark.HeaderFooter -> MarkKind.HeaderFooter
                is PageMark.TextBox -> MarkKind.TextBox
                is PageMark.Picture -> MarkKind.Picture
            }

        /** How the text of [mark] looks; null when it has none. */
        fun styleOf(mark: PageMark): MarkStyle? = when (mark) {
            is PageMark.Watermark -> mark.style
            is PageMark.HeaderFooter -> mark.style
            is PageMark.TextBox -> mark.style
            is PageMark.Picture -> null
        }

        private val PageMark.opacity: Float get() = if (this is PageMark.Picture) opacity else styleOf(this)!!.opacity

        /** Maps the page as shown, with its origin at the bottom left, to page space. */
        private fun PageGeometry.shownToPage(): PdfArray {
            val left = box.left.toDouble()
            val bottom = box.bottom.toDouble()
            val right = box.right.toDouble()
            val top = box.top.toDouble()
            return when (rotation) {
                PageRotation.None -> numbers(1.0, 0.0, 0.0, 1.0, left, bottom)
                PageRotation.Clockwise90 -> numbers(0.0, 1.0, -1.0, 0.0, right, bottom)
                PageRotation.Half -> numbers(-1.0, 0.0, 0.0, -1.0, right, top)
                PageRotation.Clockwise270 -> numbers(0.0, -1.0, 1.0, 0.0, left, top)
            }
        }

        private fun ContentStreamBuilder.draw(mark: PageMark, picture: Picture?, font: MarkFont?, page: PdfPageSize, position: Int, total: Int) {
            raw("/$ALPHA gs")
            when (mark) {
                is PageMark.Watermark -> drawWatermark(mark, font!!, page)
                is PageMark.HeaderFooter -> for ((slot, text) in mark.texts) {
                    drawHeader(slot, MarkText.expand(text, mark, position, total), mark, font!!, page)
                }
                is PageMark.TextBox -> drawTextBox(mark, font!!, page)
                is PageMark.Picture -> {
                    val box = fitInside(picture!!.width.toFloat(), picture.height.toFloat(), mark.box)
                    drawImage(picture.image, box.left.toDouble(), (page.height - box.bottom).toDouble(), box.width.toDouble(), box.height.toDouble())
                }
            }
        }

        private fun ContentStreamBuilder.drawWatermark(mark: PageMark.Watermark, font: MarkFont, page: PdfPageSize) {
            font.requireCharacters(mark.text)
            val lines = mark.text.split('\n')
            val angle = mark.degrees * PI / 180
            val widest = lines.maxOf { font.width(it, mark.style.size) }
            val tall = lines.size * mark.style.size * MarkFont.LINE_HEIGHT
            // Shrunk when it would run off the page.
            val across = widest * abs(cos(angle)) + tall * abs(sin(angle))
            val along = widest * abs(sin(angle)) + tall * abs(cos(angle))
            val scale = minOf(1.0, page.width * FILL / across, page.height * FILL / along)
            save()
            transform(
                cos(angle) * scale, sin(angle) * scale, -sin(angle) * scale, cos(angle) * scale,
                page.width / 2.0, page.height / 2.0,
            )
            drawLines(lines, font, mark.style, MarkAlign.Center, -widest / 2, widest, tall / 2)
            restore()
        }

        private fun ContentStreamBuilder.drawHeader(slot: HeaderSlot, text: String, mark: PageMark.HeaderFooter, font: MarkFont, page: PdfPageSize) {
            if (text.isBlank()) return
            font.requireCharacters(text)
            val lines = text.split('\n')
            val tall = lines.size * mark.style.size * MarkFont.LINE_HEIGHT
            val top = if (slot.top) page.height - mark.margin else mark.margin + tall
            drawLines(lines, font, mark.style, slot.align, mark.margin, page.width - 2 * mark.margin, top)
        }

        private fun ContentStreamBuilder.drawTextBox(mark: PageMark.TextBox, font: MarkFont, page: PdfPageSize) {
            font.requireCharacters(mark.text)
            val lines = MarkText.wrap(mark.text, mark.width) { font.width(it, mark.style.size) }
            drawLines(lines, font, mark.style, mark.align, mark.left, mark.width, page.height - mark.top)
        }

        private fun ContentStreamBuilder.drawLines(
            lines: List<String>,
            font: MarkFont,
            style: MarkStyle,
            align: MarkAlign,
            left: Float,
            width: Float,
            top: Float,
        ) {
            setFillRgb((style.color shr 16 and 255) / 255.0, (style.color shr 8 and 255) / 255.0, (style.color and 255) / 255.0)
            var baseline = top - style.size * MarkFont.ASCENT
            for (line in lines) {
                val free = width - font.width(line, style.size)
                val x = left + when (align) {
                    MarkAlign.Start -> 0f
                    MarkAlign.Center -> free / 2
                    MarkAlign.End -> free
                }
                if (line.isNotEmpty()) text(font.embedded, style.size.toDouble(), x.toDouble(), baseline.toDouble(), line)
                baseline -= style.size * MarkFont.LINE_HEIGHT
            }
        }

        private const val FILL = 0.9
    }
}
