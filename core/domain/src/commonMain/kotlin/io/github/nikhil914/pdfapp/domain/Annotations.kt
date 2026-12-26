package io.github.nikhil914.pdfapp.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

/** An opaque colour, 0xRRGGBB. */
@JvmInline
@Serializable
value class PdfColor(val rgb: Int) {
    val red: Float get() = (rgb shr 16 and 255) / 255f
    val green: Float get() = (rgb shr 8 and 255) / 255f
    val blue: Float get() = (rgb and 255) / 255f

    fun toHex(): String = "#" + (rgb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

    companion object {
        val Black = PdfColor(0x000000)

        fun of(red: Float, green: Float, blue: Float): PdfColor {
            fun part(value: Float) = (value.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
            return PdfColor(part(red) shl 16 or (part(green) shl 8) or part(blue))
        }

        fun parse(hex: String): PdfColor? =
            hex.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let(::PdfColor)
    }
}

@Serializable
data class AnnotationStyle(
    val color: PdfColor,
    val opacity: Float = 1f,
    /** Line width in points. */
    val width: Float = 1f,
    val fill: PdfColor? = null,
)

/** A run of marked text. The corners follow the text, so turned text keeps its slant. */
@Serializable
data class PdfQuad(val topLeft: PdfPoint, val topRight: PdfPoint, val bottomLeft: PdfPoint, val bottomRight: PdfPoint) {
    val points: List<PdfPoint> get() = listOf(topLeft, topRight, bottomLeft, bottomRight)

    companion object {
        /** [rect] covers text on a page shown with [rotation]; upright text on a turned page runs along the other axis. */
        fun of(rect: PdfRect, rotation: PageRotation = PageRotation.None): PdfQuad {
            val leftTop = PdfPoint(rect.left, rect.top)
            val rightTop = PdfPoint(rect.right, rect.top)
            val leftBottom = PdfPoint(rect.left, rect.bottom)
            val rightBottom = PdfPoint(rect.right, rect.bottom)
            return when (rotation) {
                PageRotation.None -> PdfQuad(leftTop, rightTop, leftBottom, rightBottom)
                PageRotation.Clockwise90 -> PdfQuad(leftBottom, leftTop, rightBottom, rightTop)
                PageRotation.Half -> PdfQuad(rightBottom, leftBottom, rightTop, leftTop)
                PageRotation.Clockwise270 -> PdfQuad(rightTop, rightBottom, leftTop, leftBottom)
            }
        }
    }
}

/** [pressure] runs from 0 to 1; a mouse or a finger reports 1. */
@Serializable
data class InkPoint(val x: Float, val y: Float, val pressure: Float = 1f)

enum class MarkupKind { Highlight, Underline, Squiggly, StrikeOut }

enum class BoxKind { Rectangle, Ellipse, Cloud }

@Serializable
sealed interface AnnotationShape {
    @Serializable
    @SerialName("markup")
    data class Markup(val kind: MarkupKind, val quads: List<PdfQuad>) : AnnotationShape

    /** Strokes drawn by hand. A [highlighter] tints what is under it instead of covering it. */
    @Serializable
    @SerialName("ink")
    data class Ink(val strokes: List<List<InkPoint>>, val highlighter: Boolean = false) : AnnotationShape

    @Serializable
    @SerialName("line")
    data class Line(
        val start: PdfPoint,
        val end: PdfPoint,
        val startArrow: Boolean = false,
        val endArrow: Boolean = false,
    ) : AnnotationShape

    @Serializable
    @SerialName("box")
    data class Box(val kind: BoxKind, val rect: PdfRect) : AnnotationShape

    /**
     * Shows the annotation's contents on the page. [callout] runs from the point meant to the box, or
     * is empty. [turn] is the rotation of the page the text reads upright on.
     */
    @Serializable
    @SerialName("text")
    data class TextBox(
        val rect: PdfRect,
        val fontSize: Float = 12f,
        val textColor: PdfColor = PdfColor.Black,
        val callout: List<PdfPoint> = emptyList(),
        val turn: PageRotation = PageRotation.None,
    ) : AnnotationShape

    /** A sticky note whose icon has its top left corner, as displayed, at [at]. */
    @Serializable
    @SerialName("note")
    data class Note(val at: PdfPoint, val turn: PageRotation = PageRotation.None) : AnnotationShape

    @Serializable
    @SerialName("stamp")
    data class Stamp(
        val rect: PdfRect,
        val title: String,
        val subtitle: String = "",
        val turn: PageRotation = PageRotation.None,
    ) : AnnotationShape

    /** Something this app shows and can comment on or delete, but not reshape. */
    @Serializable
    @SerialName("other")
    data class Other(val subtype: String, val rect: PdfRect) : AnnotationShape
}

@Serializable
data class AnnotationReply(
    val id: String,
    val author: String,
    val text: String,
    /** Milliseconds since 1970, or 0 when the file does not say. */
    val createdAt: Long,
)

@Serializable
data class PdfAnnotation(
    val id: String,
    val page: Int,
    val shape: AnnotationShape,
    val style: AnnotationStyle,
    val contents: String = "",
    val author: String = "",
    val createdAt: Long = 0,
    val modifiedAt: Long = 0,
    val replies: List<AnnotationReply> = emptyList(),
) {
    /** Whether both look the same on the page. Notes, dates and replies do not show there. */
    fun looksLike(other: PdfAnnotation): Boolean =
        page == other.page && shape == other.shape && style == other.style &&
            (shape !is AnnotationShape.TextBox || contents == other.contents)
}

/** Every annotation of a document, in drawing order. */
@Serializable
data class AnnotationSet(val items: List<PdfAnnotation> = emptyList()) {
    operator fun get(id: String): PdfAnnotation? = items.find { it.id == id }

    fun on(page: Int): List<PdfAnnotation> = items.filter { it.page == page }

    fun changesFrom(original: AnnotationSet): AnnotationChanges {
        val before = original.items.associateBy { it.id }
        val now = items.associateBy { it.id }
        return AnnotationChanges(
            added = items.filter { it.id !in before },
            updated = items.filter { item -> before[item.id].let { it != null && it != item } },
            removed = original.items.filter { it.id !in now }.map { it.id },
        )
    }

    /** Moves annotations with their pages. Those on deleted pages go; the first copy of a page keeps them. */
    fun through(pages: PageMap): AnnotationSet =
        AnnotationSet(items.mapNotNull { item -> pages.currentIndexOf(item.page)?.let { item.copy(page = it) } })
}

@Serializable
data class AnnotationChanges(
    val added: List<PdfAnnotation> = emptyList(),
    val updated: List<PdfAnnotation> = emptyList(),
    val removed: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = added.isEmpty() && updated.isEmpty() && removed.isEmpty()

    fun applyTo(original: AnnotationSet): AnnotationSet {
        val gone = removed.toSet()
        val changed = updated.associateBy { it.id }
        val known = original.items.mapTo(HashSet()) { it.id }
        return AnnotationSet(
            original.items.filter { it.id !in gone }.map { changed[it.id] ?: it } + added.filter { it.id !in known },
        )
    }
}
