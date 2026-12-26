package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.Mark
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PathStep
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.bounds
import io.github.nikhil914.pdfapp.domain.drawing
import io.github.nikhil914.pdfapp.engine.GlyphOutliner
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.core.parser.PdfString
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.Charset
import java.util.zip.DeflaterOutputStream

/** What this app needs to edit its own annotations again and PDF has no entry for. Other viewers skip it. */
internal const val PRIVATE = "PDFAppData"
internal const val PRINT = 4L

internal fun text(value: String): PdfString = PdfString(
    if (value.all { it.code in 32..126 || it == '\n' || it == '\t' }) {
        value.encodeToByteArray()
    } else {
        byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + value.toByteArray(Charsets.UTF_16BE)
    },
)

internal fun rectangle(rect: PdfRect) = numbers(rect.left, rect.bottom, rect.right, rect.top)

private fun numbers(vararg values: Float) = numbers(values.toList())

private fun numbers(values: List<Float>) = PdfArray(values.map { PdfReal(rounded(it).toDouble()) })

private fun points(points: List<PdfPoint>) = numbers(points.flatMap { listOf(it.x, it.y) })

private fun color(color: PdfColor) = numbers(color.red, color.green, color.blue)

private fun rounded(value: Float): BigDecimal = BigDecimal(value.toDouble()).setScale(4, RoundingMode.HALF_EVEN).stripTrailingZeros()

private fun format(value: Float): String = rounded(value).toPlainString()

/** The entries that let any viewer understand the shape, apart from its drawn appearance. */
internal fun describe(annotation: PdfAnnotation): Map<String, PdfObject> = buildMap {
    val style = annotation.style
    val shape = annotation.shape
    val own = LinkedHashMap<String, PdfObject>()
    val bounds = annotation.bounds
    fun turn(turn: PageRotation) {
        if (turn != PageRotation.None) own["Turn"] = PdfInt(turn.degrees.toLong())
    }
    put("F", PdfInt(PRINT))
    put("Rect", rectangle(bounds))
    if (style.opacity < 1f) put("CA", PdfReal(rounded(style.opacity).toDouble()))
    if (shape !is AnnotationShape.TextBox) {
        put("C", color(style.color))
        style.fill?.let { put("IC", color(it)) }
    }
    if (shape !is AnnotationShape.Markup && shape !is AnnotationShape.Note) {
        put("BS", PdfDictionary(mapOf("W" to PdfReal(rounded(style.width).toDouble()), "S" to PdfName("S"))))
    }
    when (shape) {
        is AnnotationShape.Markup -> {
            put("Subtype", PdfName(shape.kind.name))
            put("QuadPoints", points(shape.quads.flatMap { it.points }))
        }
        is AnnotationShape.Ink -> {
            put("Subtype", PdfName("Ink"))
            put("InkList", PdfArray(shape.strokes.map { stroke -> points(stroke.map { PdfPoint(it.x, it.y) }) }))
            if (shape.highlighter) put("BM", PdfName("Multiply"))
            if (shape.strokes.any { stroke -> stroke.any { it.pressure < 1f } }) {
                own["Pressure"] = PdfArray(shape.strokes.map { stroke -> numbers(stroke.map { it.pressure }) })
            }
        }
        is AnnotationShape.Line -> {
            put("Subtype", PdfName("Line"))
            put("L", points(listOf(shape.start, shape.end)))
            put("LE", PdfArray(listOf(shape.startArrow, shape.endArrow).map { PdfName(if (it) "OpenArrow" else "None") }))
        }
        is AnnotationShape.Box -> {
            put("Subtype", PdfName(if (shape.kind == BoxKind.Ellipse) "Circle" else "Square"))
            if (shape.kind == BoxKind.Cloud) put("BE", PdfDictionary(mapOf("S" to PdfName("C"), "I" to PdfInt(1))))
        }
        is AnnotationShape.TextBox -> {
            put("Subtype", PdfName("FreeText"))
            val ink = shape.textColor
            put("DA", text("/Helv ${format(shape.fontSize)} Tf ${format(ink.red)} ${format(ink.green)} ${format(ink.blue)} rg"))
            style.fill?.let { put("C", color(it)) }
            own["Border"] = color(style.color)
            turn(shape.turn)
            if (shape.callout.isNotEmpty()) {
                put("IT", PdfName("FreeTextCallout"))
                put("CL", points(shape.callout))
                put("LE", PdfName("OpenArrow"))
                val rect = shape.rect
                put("RD", numbers(rect.left - bounds.left, rect.bottom - bounds.bottom, bounds.right - rect.right, bounds.top - rect.top))
            }
        }
        is AnnotationShape.Note -> {
            put("Subtype", PdfName("Text"))
            put("Name", PdfName("Comment"))
            turn(shape.turn)
        }
        is AnnotationShape.Stamp -> {
            put("Subtype", PdfName("Stamp"))
            put("Name", PdfName("#" + shape.title.filter { it.isLetterOrDigit() && it.code < 128 }.ifEmpty { "Stamp" }))
            own["Title"] = text(shape.title)
            if (shape.subtitle.isNotEmpty()) own["Subtitle"] = text(shape.subtitle)
            turn(shape.turn)
        }
        is AnnotationShape.Other -> Unit
    }
    if (own.isNotEmpty()) put(PRIVATE, PdfDictionary(own))
}

/** The drawn look, in page coordinates. Null when only the file knows it. */
internal fun appearance(annotation: PdfAnnotation, outliner: GlyphOutliner?, font: (bold: Boolean) -> PdfReference): PdfStream? {
    val drawing = annotation.drawing() ?: return null
    val out = StringBuilder("/G gs 1 j 1 J\n")
    val fonts = LinkedHashMap<String, PdfObject>()
    for (mark in drawing.marks) {
        when (mark) {
            is Mark.Path -> path(out, mark)
            is Mark.Text -> {
                val outline = if (outliner != null && !isStandard(mark.text)) outliner.outline(mark.text, mark.size, mark.bold) else emptyList()
                if (outline.isNotEmpty()) {
                    path(out, Mark.Path(outline.map { it.placed(mark.at, mark.turn) }, null, 0f, mark.color))
                } else {
                    val name = if (mark.bold) "HeBo" else "Helv"
                    fonts.getOrPut(name) { font(mark.bold) }
                    val (cos, sin) = direction(mark.turn)
                    out.append(rgb(mark.color)).append(" rg BT /$name ${format(mark.size)} Tf ")
                    out.append("$cos $sin ${-sin} $cos ${format(mark.at.x)} ${format(mark.at.y)} Tm <")
                    mark.text.toByteArray(WINDOWS).joinTo(out, "") { "%02X".format(it) }
                    out.append("> Tj ET\n")
                }
            }
        }
    }
    val state = buildMap<String, PdfObject> {
        put("Type", PdfName("ExtGState"))
        val opacity = PdfReal(rounded(drawing.opacity).toDouble())
        put("CA", opacity)
        put("ca", opacity)
        put("BM", PdfName(if (drawing.multiply) "Multiply" else "Normal"))
    }
    val resources = buildMap<String, PdfObject> {
        put("ExtGState", PdfDictionary(mapOf("G" to PdfDictionary(state))))
        if (fonts.isNotEmpty()) put("Font", PdfDictionary(fonts))
    }
    val packed = ByteArrayOutputStream()
    DeflaterOutputStream(packed).use { it.write(out.toString().toByteArray(Charsets.US_ASCII)) }
    val dictionary = mapOf(
        "Type" to PdfName("XObject"),
        "Subtype" to PdfName("Form"),
        "FormType" to PdfInt(1),
        "BBox" to rectangle(drawing.bounds),
        "Resources" to PdfDictionary(resources),
        "Filter" to PdfName("FlateDecode"),
        "Length" to PdfInt(packed.size().toLong()),
    )
    return PdfStream(PdfDictionary(dictionary), packed.toByteArray())
}

internal fun standardFont(bold: Boolean) = PdfDictionary(
    mapOf(
        "Type" to PdfName("Font"),
        "Subtype" to PdfName("Type1"),
        "BaseFont" to PdfName(if (bold) "Helvetica-Bold" else "Helvetica"),
        "Encoding" to PdfName("WinAnsiEncoding"),
    ),
)

private fun path(out: StringBuilder, mark: Mark.Path) {
    mark.stroke?.let { out.append(rgb(it)).append(" RG ${format(mark.width)} w ") }
    mark.fill?.let { out.append(rgb(it)).append(" rg ") }
    fun point(point: PdfPoint) = "${format(point.x)} ${format(point.y)}"
    for (step in mark.steps) {
        when (step) {
            is PathStep.Move -> out.append(point(step.to)).append(" m ")
            is PathStep.Line -> out.append(point(step.to)).append(" l ")
            is PathStep.Curve -> out.append("${point(step.control1)} ${point(step.control2)} ${point(step.to)} c ")
            PathStep.Close -> out.append("h ")
        }
    }
    out.append(if (mark.stroke != null && mark.fill != null) "B\n" else if (mark.fill != null) "f\n" else "S\n")
}

private fun rgb(color: PdfColor) = "${format(color.red)} ${format(color.green)} ${format(color.blue)}"

private val WINDOWS: Charset = Charset.forName("windows-1252")

private fun isStandard(text: String) = WINDOWS.newEncoder().canEncode(text)

/** Cosine and sine of the angle text is written at to read upright on a turned page. */
private fun direction(turn: PageRotation): Pair<Int, Int> = when (turn) {
    PageRotation.None -> 1 to 0
    PageRotation.Clockwise90 -> 0 to 1
    PageRotation.Half -> -1 to 0
    PageRotation.Clockwise270 -> 0 to -1
}

private fun PathStep.placed(at: PdfPoint, turn: PageRotation): PathStep {
    val (cos, sin) = direction(turn)
    fun PdfPoint.place() = PdfPoint(at.x + x * cos - y * sin, at.y + x * sin + y * cos)
    return when (this) {
        is PathStep.Move -> PathStep.Move(to.place())
        is PathStep.Line -> PathStep.Line(to.place())
        is PathStep.Curve -> PathStep.Curve(control1.place(), control2.place(), to.place())
        PathStep.Close -> this
    }
}
