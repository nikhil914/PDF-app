package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.AnnotationReply
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfDate
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.domain.PdfQuad
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfString

internal class StoredReply(val position: Int, val dictionary: PdfDictionary)

internal class StoredAnnotation(
    val annotation: PdfAnnotation,
    val dictionary: PdfDictionary,
    /** Its own place in the page's list, then those of its pop-up, replies and review marks. */
    val positions: List<Int>,
    val replies: Map<String, StoredReply>,
)

@OptIn(KiteRawApi::class)
internal class PageAnnotations(
    val index: Int,
    val reference: PdfReference,
    val items: List<PdfObject>,
    val entries: List<StoredAnnotation>,
) {
    companion object {
        fun read(document: PdfDocument, index: Int, reference: PdfReference): PageAnnotations {
            val page = document.resolve(reference) as? PdfDictionary
            val items = page?.getArray("Annots", document)?.items.orEmpty()
            val dictionaries = items.map { it.resolve(document) as? PdfDictionary }
            val byReference = items.withIndex().filter { it.value is PdfReference }.associate { it.value as PdfReference to it.index }

            /** The annotation another one belongs to, or null when it stands by itself. */
            fun parent(position: Int): Int? {
                val dictionary = dictionaries[position] ?: return null
                val key = if (dictionary.getName("Subtype") == "Popup") "Parent" else "IRT"
                return dictionary.getRef(key)?.let(byReference::get)
            }

            fun root(position: Int): Int {
                var at = position
                // Damaged files can make two comments answer each other.
                repeat(items.size) { at = parent(at) ?: return at }
                return position
            }

            val followers = items.indices.filter { root(it) != it }.groupBy(::root)
            val taken = HashSet<String>()
            fun id(position: Int): String {
                val dictionary = dictionaries[position]!!
                val name = dictionary.string("NM", document)
                val fallback = (items[position] as? PdfReference)?.let { "object-${it.objectNumber}" } ?: "page-$index-$position"
                return if (!name.isNullOrBlank() && taken.add(name)) name else fallback.also(taken::add)
            }

            val entries = items.indices.mapNotNull { position ->
                val dictionary = dictionaries[position] ?: return@mapNotNull null
                if (root(position) != position) return@mapNotNull null
                val reader = AnnotationReader(dictionary, document)
                val shape = runCatching { reader.shape() }.getOrNull() ?: return@mapNotNull null
                val own = followers[position].orEmpty()
                val popup = dictionary.getRef("Popup")?.let(byReference::get)
                val replies = own.filter { dictionaries[it]!!.isReply(document) }.associateBy(::id)
                val annotation = PdfAnnotation(
                    id = id(position),
                    page = index,
                    shape = shape,
                    style = reader.style(shape),
                    contents = dictionary.string("Contents", document).orEmpty().replace("\r\n", "\n").replace('\r', '\n'),
                    author = dictionary.string("T", document).orEmpty(),
                    createdAt = dictionary.date("CreationDate", document) ?: dictionary.date("M", document) ?: 0,
                    modifiedAt = dictionary.date("M", document) ?: 0,
                    replies = replies.map { (id, at) ->
                        val reply = dictionaries[at]!!
                        AnnotationReply(
                            id,
                            reply.string("T", document).orEmpty(),
                            reply.string("Contents", document).orEmpty(),
                            reply.date("CreationDate", document) ?: reply.date("M", document) ?: 0,
                        )
                    }.sortedBy { it.createdAt },
                )
                StoredAnnotation(
                    annotation,
                    dictionary,
                    (listOf(position) + listOfNotNull(popup) + own).distinct(),
                    replies.mapValues { (_, at) -> StoredReply(at, dictionaries[at]!!) },
                )
            }
            return PageAnnotations(index, reference, items, entries)
        }

        private fun PdfDictionary.isReply(document: PdfDocument) =
            getName("Subtype") == "Text" && getName("RT") != "Group" && this["StateModel"] == null &&
                !string("Contents", document).isNullOrEmpty()
    }
}

private fun PdfDictionary.string(key: String, document: PdfDocument): String? = (this[key]?.resolve(document) as? PdfString)?.asText()

private fun PdfDictionary.date(key: String, document: PdfDocument): Long? = string(key, document)?.let(PdfDate::parse)

private fun PdfObject.number(): Float? = when (this) {
    is PdfReal -> value.toFloat()
    is PdfInt -> value.toFloat()
    else -> null
}?.takeIf { it.isFinite() }

private class AnnotationReader(private val dictionary: PdfDictionary, private val document: PdfDocument) {
    private val own = dictionary.getDict(PRIVATE, document)
    private val rect = numbers(dictionary, "Rect").takeIf { it.size == 4 }?.let { (a, b, c, d) ->
        PdfRect(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d))
    }

    private fun numbers(from: PdfDictionary, key: String): List<Float> = numbers(from[key]?.resolve(document))

    private fun numbers(value: PdfObject?): List<Float> = (value as? PdfArray)?.mapNotNull { it.resolve(document).number() }.orEmpty()

    private fun name(from: PdfDictionary?, key: String): String? = (from?.get(key)?.resolve(document) as? PdfName)?.value

    private fun points(values: List<Float>) = values.chunked(2).filter { it.size == 2 }.map { (x, y) -> PdfPoint(x, y) }

    private val turn: PageRotation
        get() = PageRotation.ofQuarterTurns(((own?.getInt("Turn") ?: 0) / 90).toInt())

    /** Null for what is not a comment, such as a link or a form field, or is hidden. */
    fun shape(): AnnotationShape? {
        val rect = rect ?: return null
        val flags = (dictionary["F"]?.resolve(document) as? PdfInt)?.value ?: 0
        if (flags and HIDDEN != 0L) return null
        val subtype = dictionary.getName("Subtype") ?: return null
        val other = AnnotationShape.Other(subtype, rect)
        return when (subtype) {
            "Highlight" -> markup(MarkupKind.Highlight) ?: other
            "Underline" -> markup(MarkupKind.Underline) ?: other
            "Squiggly" -> markup(MarkupKind.Squiggly) ?: other
            "StrikeOut" -> markup(MarkupKind.StrikeOut) ?: other
            "Ink" -> ink() ?: other
            "Line" -> line() ?: other
            "Square" -> AnnotationShape.Box(if (cloudy()) BoxKind.Cloud else BoxKind.Rectangle, inner(rect))
            "Circle" -> if (cloudy()) other else AnnotationShape.Box(BoxKind.Ellipse, inner(rect))
            "FreeText" -> {
                val (size, color) = defaultAppearance()
                AnnotationShape.TextBox(inner(rect), size, color, points(numbers(dictionary, "CL")), turn)
            }
            "Text" -> AnnotationShape.Note(
                when (turn) {
                    PageRotation.None -> PdfPoint(rect.left, rect.top)
                    PageRotation.Clockwise90 -> PdfPoint(rect.left, rect.bottom)
                    PageRotation.Half -> PdfPoint(rect.right, rect.bottom)
                    PageRotation.Clockwise270 -> PdfPoint(rect.right, rect.top)
                },
                turn,
            )
            "Stamp" -> own?.string("Title", document)?.let { title ->
                AnnotationShape.Stamp(rect, title, own.string("Subtitle", document).orEmpty(), turn)
            } ?: other
            "Polygon", "PolyLine", "Caret", "FileAttachment", "Redact" -> other
            else -> null
        }
    }

    fun style(shape: AnnotationShape): AnnotationStyle {
        val border = dictionary.getDict("BS", document)?.let { numberOf(it, "W") } ?: numbers(dictionary, "Border").getOrNull(2) ?: 1f
        val color = color(dictionary, "C")
        return if (shape is AnnotationShape.TextBox) {
            // In a text box the colour is the paper, and the frame follows the text unless this app says otherwise.
            AnnotationStyle(own?.let { color(it, "Border") } ?: shape.textColor, opacity(), border, color)
        } else {
            AnnotationStyle(
                color ?: if (shape is AnnotationShape.Note) PdfColor(0xFFE633) else PdfColor.Black,
                opacity(),
                border,
                color(dictionary, "IC"),
            )
        }
    }

    private fun opacity() = (numberOf(dictionary, "CA") ?: 1f).coerceIn(0f, 1f)

    private fun numberOf(from: PdfDictionary, key: String): Float? = from[key]?.resolve(document)?.number()

    private fun color(from: PdfDictionary, key: String): PdfColor? = color(numbers(from, key))

    private fun color(parts: List<Float>): PdfColor? = when (parts.size) {
        1 -> PdfColor.of(parts[0], parts[0], parts[0])
        3 -> PdfColor.of(parts[0], parts[1], parts[2])
        4 -> (1 - parts[3]).let { PdfColor.of((1 - parts[0]) * it, (1 - parts[1]) * it, (1 - parts[2]) * it) }
        else -> null
    }

    private fun cloudy() = name(dictionary.getDict("BE", document), "S") == "C"

    /** The rectangle less the margins that /RD sets aside for effects and callouts. */
    private fun inner(rect: PdfRect): PdfRect {
        val margins = numbers(dictionary, "RD").takeIf { it.size == 4 } ?: return rect
        val (left, bottom, right, top) = margins
        val inner = PdfRect(rect.left + left, rect.bottom + bottom, rect.right - right, rect.top - top)
        return if (margins.all { it >= 0f } && inner.width > 0f && inner.height > 0f) inner else rect
    }

    private fun markup(kind: MarkupKind): AnnotationShape? {
        val quads = numbers(dictionary, "QuadPoints").chunked(8).filter { it.size == 8 }.map {
            val (topLeft, topRight, bottomLeft, bottomRight) = points(it)
            PdfQuad(topLeft, topRight, bottomLeft, bottomRight)
        }
        return if (quads.isEmpty()) null else AnnotationShape.Markup(kind, quads)
    }

    private fun ink(): AnnotationShape? {
        val lists = (dictionary["InkList"]?.resolve(document) as? PdfArray) ?: return null
        val pressures = (own?.get("Pressure")?.resolve(document) as? PdfArray)
        val strokes = lists.mapIndexed { index, list ->
            val points = points(numbers(list.resolve(document)))
            val pressure = numbers(pressures?.getOrNull(index)?.resolve(document))
            points.mapIndexed { at, point -> InkPoint(point.x, point.y, pressure.getOrNull(at) ?: 1f) }
        }.filter { it.isNotEmpty() }
        return if (strokes.isEmpty()) null else AnnotationShape.Ink(strokes, name(dictionary, "BM") == "Multiply")
    }

    private fun line(): AnnotationShape? {
        val points = points(numbers(dictionary, "L"))
        if (points.size != 2) return null
        val ends = (dictionary["LE"]?.resolve(document) as? PdfArray)?.map { (it.resolve(document) as? PdfName)?.value }.orEmpty()
        // An end this app cannot draw would be lost by reshaping the line.
        if (ends.any { it != null && it != "None" && it !in ARROWS }) return null
        return AnnotationShape.Line(points[0], points[1], ends.getOrNull(0) in ARROWS, ends.getOrNull(1) in ARROWS)
    }

    private fun defaultAppearance(): Pair<Float, PdfColor> {
        val parts = dictionary.string("DA", document).orEmpty().trim().split(Regex("\\s+"))
        val size = parts.indexOf("Tf").takeIf { it > 0 }?.let { parts[it - 1].toFloatOrNull() }?.takeIf { it > 0f } ?: 12f
        for ((operator, count) in listOf("rg" to 3, "g" to 1, "k" to 4)) {
            val at = parts.indexOf(operator)
            if (at < count) continue
            color(parts.subList(at - count, at).mapNotNull { it.toFloatOrNull() })?.let { return size to it }
        }
        return size to PdfColor.Black
    }

    private companion object {
        const val HIDDEN = 2L
        val ARROWS = setOf("OpenArrow", "ClosedArrow")
    }
}
