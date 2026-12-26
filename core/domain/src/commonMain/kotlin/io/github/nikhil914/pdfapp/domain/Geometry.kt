package io.github.nikhil914.pdfapp.domain

import kotlinx.serialization.Serializable

/** A point in PDF user space: points, origin bottom-left, unrotated. */
@Serializable
data class PdfPoint(val x: Float, val y: Float)

/** A rectangle in PDF user space. [bottom] is below [top]. */
@Serializable
data class PdfRect(val left: Float, val bottom: Float, val right: Float, val top: Float) {
    val width: Float get() = right - left
    val height: Float get() = top - bottom

    operator fun contains(point: PdfPoint): Boolean =
        point.x in left..right && point.y in bottom..top

    fun union(other: PdfRect): PdfRect = PdfRect(
        minOf(left, other.left),
        minOf(bottom, other.bottom),
        maxOf(right, other.right),
        maxOf(top, other.top),
    )
}

data class PdfPageSize(val width: Float, val height: Float)

/** Clockwise page rotation, as stored in the page's /Rotate entry. */
enum class PageRotation(val degrees: Int) {
    None(0),
    Clockwise90(90),
    Half(180),
    Clockwise270(270),
    ;

    val swapsAxes: Boolean get() = this == Clockwise90 || this == Clockwise270

    companion object {
        fun ofQuarterTurns(turns: Int): PageRotation = entries[turns.mod(4)]
    }
}

/** The visible box of a page and how it is turned for display. */
data class PageGeometry(val box: PdfRect, val rotation: PageRotation) {
    /** Size as displayed, in points. */
    val displaySize: PdfPageSize =
        if (rotation.swapsAxes) PdfPageSize(box.height, box.width) else PdfPageSize(box.width, box.height)
}

/** A point on screen: pixels, origin top-left. */
data class ViewPoint(val x: Float, val y: Float)

data class ViewRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    operator fun contains(point: ViewPoint): Boolean =
        point.x in left..right && point.y in top..bottom

    fun intersects(other: ViewRect): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom
}
