package io.github.nikhil914.pdfapp.organizer

import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PdfPageSize

/** Which parts of a crop frame a drag moves. */
data class CropGrip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean) {
    val isInside: Boolean get() = left && top && right && bottom
}

/** The crop frame on a page of [page] points, edited by dragging. */
data class CropFrame(val page: PdfPageSize, val margins: PageMargins = PageMargins()) {
    /** What a drag that starts at [x], [y] moves; null outside the frame. [reach] is how close to an edge counts. */
    fun grip(x: Float, y: Float, reach: Float): CropGrip? {
        val right = page.width - margins.right
        val bottom = page.height - margins.bottom
        if (x < margins.left - reach || x > right + reach || y < margins.top - reach || y > bottom + reach) return null
        val nearLeft = x - margins.left
        val nearRight = right - x
        val nearTop = y - margins.top
        val nearBottom = bottom - y
        val grip = CropGrip(
            left = nearLeft < reach && nearLeft <= nearRight,
            top = nearTop < reach && nearTop <= nearBottom,
            right = nearRight < reach && nearRight < nearLeft,
            bottom = nearBottom < reach && nearBottom < nearTop,
        )
        return if (grip == CropGrip(false, false, false, false)) CropGrip(true, true, true, true) else grip
    }

    fun drag(grip: CropGrip, dx: Float, dy: Float): CropFrame {
        if (grip.isInside) {
            val x = dx.coerceIn(-margins.left, margins.right)
            val y = dy.coerceIn(-margins.top, margins.bottom)
            return copy(margins = PageMargins(margins.left + x, margins.top + y, margins.right - x, margins.bottom - y))
        }
        fun moved(edge: Float, by: Float, opposite: Float, length: Float) =
            (edge + by).coerceIn(0f, maxOf(0f, length - opposite - PageMargins.MIN_VISIBLE))
        return copy(
            margins = margins.copy(
                left = if (grip.left) moved(margins.left, dx, margins.right, page.width) else margins.left,
                top = if (grip.top) moved(margins.top, dy, margins.bottom, page.height) else margins.top,
                right = if (grip.right) moved(margins.right, -dx, margins.left, page.width) else margins.right,
                bottom = if (grip.bottom) moved(margins.bottom, -dy, margins.top, page.height) else margins.bottom,
            ),
        )
    }
}
