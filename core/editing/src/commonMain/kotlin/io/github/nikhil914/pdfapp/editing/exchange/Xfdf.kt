package io.github.nikhil914.pdfapp.editing.exchange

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
import io.github.nikhil914.pdfapp.domain.bounds
import kotlin.math.roundToLong

/** The comment format Acrobat and other editors share (ISO 19444-1). */
object Xfdf {
    fun write(items: List<PdfAnnotation>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<xfdf xmlns=\"http://ns.adobe.com/xfdf/\" xmlns:app=\"$NAMESPACE\" xml:space=\"preserve\">\n<annots>\n")
        for (item in items) {
            if (item.shape is AnnotationShape.Other) continue
            annotation(item)
            for (reply in item.replies) {
                val attributes = linkedMapOf(
                    "page" to "${item.page}",
                    "rect" to rect(item.bounds),
                    "name" to reply.id,
                    "inreplyto" to item.id,
                    "replyType" to "reply",
                    "title" to reply.author,
                    "flags" to "print",
                )
                if (reply.createdAt != 0L) {
                    attributes["creationdate"] = PdfDate.format(reply.createdAt)
                    attributes["date"] = PdfDate.format(reply.createdAt)
                }
                element("text", attributes, contents(reply.text))
            }
        }
        append("</annots>\n</xfdf>\n")
    }

    private fun StringBuilder.annotation(item: PdfAnnotation) {
        val shape = item.shape
        val style = item.style
        val bounds = item.bounds
        val attributes = linkedMapOf(
            "page" to "${item.page}",
            "rect" to rect(bounds),
            "name" to item.id,
            "title" to item.author,
            "flags" to "print",
        )
        if (item.createdAt != 0L) attributes["creationdate"] = PdfDate.format(item.createdAt)
        if (item.modifiedAt != 0L) attributes["date"] = PdfDate.format(item.modifiedAt)
        if (style.opacity < 1f) attributes["opacity"] = number(style.opacity)
        if (shape !is AnnotationShape.TextBox) {
            attributes["color"] = style.color.toHex()
            style.fill?.let { attributes["interior-color"] = it.toHex() }
        }
        if (shape !is AnnotationShape.Markup && shape !is AnnotationShape.Note) attributes["width"] = number(style.width)
        fun turn(turn: PageRotation) {
            if (turn != PageRotation.None) attributes["app:turn"] = "${turn.degrees}"
        }
        var inside = ""
        val name = when (shape) {
            is AnnotationShape.Markup -> {
                attributes["coords"] = numbers(shape.quads.flatMap { it.points })
                shape.kind.name.lowercase()
            }
            is AnnotationShape.Ink -> {
                inside = shape.strokes.joinToString("", "<inklist>", "</inklist>") { stroke ->
                    val pressure = if (stroke.any { it.pressure < 1f }) {
                        " app:pressure=\"${stroke.joinToString(",") { number(it.pressure) }}\""
                    } else {
                        ""
                    }
                    "<gesture$pressure>${stroke.joinToString(";") { "${number(it.x)},${number(it.y)}" }}</gesture>"
                }
                if (shape.highlighter) attributes["app:highlighter"] = "true"
                "ink"
            }
            is AnnotationShape.Line -> {
                attributes["start"] = numbers(listOf(shape.start))
                attributes["end"] = numbers(listOf(shape.end))
                attributes["head"] = if (shape.startArrow) "OpenArrow" else "None"
                attributes["tail"] = if (shape.endArrow) "OpenArrow" else "None"
                "line"
            }
            is AnnotationShape.Box -> {
                if (shape.kind == BoxKind.Cloud) {
                    attributes["style"] = "cloudy"
                    attributes["intensity"] = "1"
                }
                if (shape.kind == BoxKind.Ellipse) "circle" else "square"
            }
            is AnnotationShape.TextBox -> {
                style.fill?.let { attributes["color"] = it.toHex() }
                attributes["app:border"] = style.color.toHex()
                turn(shape.turn)
                if (shape.callout.isNotEmpty()) {
                    attributes["IT"] = "FreeTextCallout"
                    attributes["callout"] = numbers(shape.callout)
                    attributes["head"] = "OpenArrow"
                    val box = shape.rect
                    attributes["fringe"] = listOf(
                        box.left - bounds.left, box.bottom - bounds.bottom, bounds.right - box.right, bounds.top - box.top,
                    ).joinToString(",") { number(it) }
                }
                val ink = shape.textColor
                inside = "<defaultappearance>/Helv ${number(shape.fontSize)} Tf ${number(ink.red)} ${number(ink.green)} ${number(ink.blue)} rg</defaultappearance>"
                "freetext"
            }
            is AnnotationShape.Note -> {
                attributes["icon"] = "Comment"
                turn(shape.turn)
                "text"
            }
            is AnnotationShape.Stamp -> {
                attributes["icon"] = shape.title
                attributes["app:title"] = shape.title
                if (shape.subtitle.isNotEmpty()) attributes["app:subtitle"] = shape.subtitle
                turn(shape.turn)
                "stamp"
            }
            is AnnotationShape.Other -> return
        }
        element(name, attributes, contents(item.contents) + inside)
    }

    private fun contents(text: String) = if (text.isEmpty()) "" else "<contents>${escapeXml(text)}</contents>"

    private fun StringBuilder.element(name: String, attributes: Map<String, String>, inside: String) {
        append('<').append(name)
        for ((key, value) in attributes) append(' ').append(key).append("=\"").append(escapeXml(value)).append('"')
        if (inside.isEmpty()) append("/>\n") else append('>').append(inside).append("</").append(name).append(">\n")
    }

    private fun rect(rect: PdfRect) = listOf(rect.left, rect.bottom, rect.right, rect.top).joinToString(",") { number(it) }

    private fun numbers(points: List<PdfPoint>) = points.joinToString(",") { "${number(it.x)},${number(it.y)}" }

    private fun number(value: Float): String {
        val scaled = (value * 10_000.0).roundToLong()
        val whole = scaled / 10_000
        val part = kotlin.math.abs(scaled % 10_000).toString().padStart(4, '0').trimEnd('0')
        val sign = if (scaled < 0 && whole == 0L) "-" else ""
        return if (part.isEmpty()) "$whole" else "$sign$whole.$part"
    }

    fun read(text: String): ImportedAnnotations {
        val root = XmlReader(text).read()
        if (root.name.substringAfter(':') != "xfdf") throw ExchangeException("This is not an XFDF comment file.")
        val elements = root.child("annots")?.children.orEmpty()
        val (answers, comments) = elements.partition { it.attributes["inreplyto"] != null }
        val parents = answers.mapNotNull { answer -> answer.attributes["name"]?.let { it to answer.attributes.getValue("inreplyto") } }.toMap()
        fun root(answer: XmlElement): String {
            var id = answer.attributes.getValue("inreplyto")
            repeat(parents.size) { id = parents[id] ?: return id }
            return id
        }
        val replies = answers.filter { it.name == "text" && it.attributes["statemodel"] == null }.groupBy(::root)
        var number = 0
        var skipped = 0
        val items = comments.mapNotNull { element ->
            if (element.name == "popup") return@mapNotNull null
            number++
            val item = Reading(element, "xfdf-$number").annotation()
            if (item == null) skipped++
            item?.copy(
                replies = replies[element.attributes["name"]].orEmpty().mapIndexed { index, reply ->
                    Reading(reply, "${item.id}-reply-${index + 1}").reply()
                }.sortedBy { it.createdAt },
            )
        }
        return ImportedAnnotations(items, skipped)
    }

    private class Reading(private val element: XmlElement, private val fallbackId: String) {
        private val attributes = element.attributes

        private val id get() = attributes["name"]?.ifBlank { null } ?: fallbackId

        private val contents
            get() = (element.child("contents")?.text ?: element.child("contents-richtext")?.plainText()?.trim().orEmpty())
                .replace("\r\n", "\n").replace('\r', '\n')

        private fun numbers(text: String?): List<Float> =
            text?.split(',', ';', ' ', '\n')?.filter { it.isNotBlank() }?.map { part ->
                part.trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return emptyList()
            }.orEmpty()

        private fun points(text: String?) = numbers(text).chunked(2).filter { it.size == 2 }.map { (x, y) -> PdfPoint(x, y) }

        private fun color(key: String) = attributes[key]?.let(PdfColor::parse)

        private fun date(key: String) = attributes[key]?.let(PdfDate::parse)

        fun reply() = AnnotationReply(id, attributes["title"].orEmpty(), contents, date("creationdate") ?: date("date") ?: 0)

        fun annotation(): PdfAnnotation? {
            val page = attributes["page"]?.trim()?.toIntOrNull() ?: return null
            val shape = shape() ?: return null
            val width = attributes["width"]?.toFloatOrNull()?.takeIf { it in 0f..200f } ?: 1f
            val opacity = attributes["opacity"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
            val style = if (shape is AnnotationShape.TextBox) {
                AnnotationStyle(color("app:border") ?: shape.textColor, opacity, width, color("color"))
            } else {
                AnnotationStyle(color("color") ?: PdfColor.Black, opacity, width, color("interior-color"))
            }
            return PdfAnnotation(
                id, page, shape, style, contents, attributes["title"].orEmpty(),
                date("creationdate") ?: date("date") ?: 0, date("date") ?: 0,
            )
        }

        private fun shape(): AnnotationShape? {
            val rect = numbers(attributes["rect"]).takeIf { it.size == 4 }?.let { (a, b, c, d) ->
                PdfRect(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d))
            }
            val turn = PageRotation.ofQuarterTurns((attributes["app:turn"]?.toIntOrNull() ?: 0) / 90)
            return when (element.name) {
                "highlight" -> markup(MarkupKind.Highlight)
                "underline" -> markup(MarkupKind.Underline)
                "squiggly" -> markup(MarkupKind.Squiggly)
                "strikeout" -> markup(MarkupKind.StrikeOut)
                "ink" -> ink()
                "line" -> {
                    val start = points(attributes["start"]).firstOrNull() ?: return null
                    val end = points(attributes["end"]).firstOrNull() ?: return null
                    AnnotationShape.Line(start, end, "Arrow" in attributes["head"].orEmpty(), "Arrow" in attributes["tail"].orEmpty())
                }
                "square" -> rect?.let {
                    AnnotationShape.Box(if (attributes["style"] == "cloudy") BoxKind.Cloud else BoxKind.Rectangle, inner(it))
                }
                "circle" -> rect?.let { AnnotationShape.Box(BoxKind.Ellipse, inner(it)) }
                "freetext" -> rect?.let { textBox(inner(it), turn) }
                "text" -> rect?.let {
                    AnnotationShape.Note(
                        when (turn) {
                            PageRotation.None -> PdfPoint(it.left, it.top)
                            PageRotation.Clockwise90 -> PdfPoint(it.left, it.bottom)
                            PageRotation.Half -> PdfPoint(it.right, it.bottom)
                            PageRotation.Clockwise270 -> PdfPoint(it.right, it.top)
                        },
                        turn,
                    )
                }
                "stamp" -> rect?.let {
                    val title = attributes["app:title"] ?: attributes["icon"]?.removePrefix("#")?.ifBlank { null } ?: "Stamp"
                    AnnotationShape.Stamp(it, title, attributes["app:subtitle"].orEmpty(), turn)
                }
                else -> null
            }
        }

        private fun inner(rect: PdfRect): PdfRect {
            val fringe = numbers(attributes["fringe"]).takeIf { it.size == 4 } ?: return rect
            val (left, bottom, right, top) = fringe
            val inner = PdfRect(rect.left + left, rect.bottom + bottom, rect.right - right, rect.top - top)
            return if (fringe.all { it >= 0f } && inner.width > 0f && inner.height > 0f) inner else rect
        }

        private fun markup(kind: MarkupKind): AnnotationShape? {
            val quads = points(attributes["coords"]).chunked(4).filter { it.size == 4 }.map { (a, b, c, d) -> PdfQuad(a, b, c, d) }
            return if (quads.isEmpty()) null else AnnotationShape.Markup(kind, quads)
        }

        private fun ink(): AnnotationShape? {
            val strokes = element.child("inklist")?.children.orEmpty().map { gesture ->
                val pressure = numbers(gesture.attributes["app:pressure"])
                points(gesture.text).mapIndexed { index, point -> InkPoint(point.x, point.y, pressure.getOrNull(index)?.coerceIn(0f, 1f) ?: 1f) }
            }.filter { it.isNotEmpty() }
            return if (strokes.isEmpty()) null else AnnotationShape.Ink(strokes, attributes["app:highlighter"] == "true")
        }

        private fun textBox(rect: PdfRect, turn: PageRotation): AnnotationShape {
            val parts = element.child("defaultappearance")?.text.orEmpty().trim().split(' ', '\n').filter { it.isNotEmpty() }
            val size = parts.indexOf("Tf").takeIf { it > 0 }?.let { parts[it - 1].toFloatOrNull() }?.takeIf { it > 0f } ?: 12f
            val color = parts.indexOf("rg").takeIf { it >= 3 }?.let { at ->
                parts.subList(at - 3, at).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }
            }
            return AnnotationShape.TextBox(
                rect, size, color?.let { (r, g, b) -> PdfColor.of(r, g, b) } ?: PdfColor.Black, points(attributes["callout"]), turn,
            )
        }
    }

    private const val NAMESPACE = "https://github.com/nikhil914/PDF-app/xfdf"
}
