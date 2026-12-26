package io.github.nikhil914.pdfapp.domain

/**
 * Converts between PDF user space and pixels relative to the top-left corner of the displayed page.
 * [scale] is pixels per point.
 */
class CoordinateMapper(private val page: PageGeometry, private val scale: Float) {
    init {
        require(scale > 0f) { "scale must be positive" }
    }

    fun toView(point: PdfPoint): ViewPoint {
        val x = point.x - page.box.left
        val y = point.y - page.box.bottom
        val w = page.box.width
        val h = page.box.height
        return when (page.rotation) {
            PageRotation.None -> ViewPoint(x * scale, (h - y) * scale)
            PageRotation.Clockwise90 -> ViewPoint(y * scale, x * scale)
            PageRotation.Half -> ViewPoint((w - x) * scale, y * scale)
            PageRotation.Clockwise270 -> ViewPoint((h - y) * scale, (w - x) * scale)
        }
    }

    fun toPdf(point: ViewPoint): PdfPoint {
        val vx = point.x / scale
        val vy = point.y / scale
        val w = page.box.width
        val h = page.box.height
        val (x, y) = when (page.rotation) {
            PageRotation.None -> vx to h - vy
            PageRotation.Clockwise90 -> vy to vx
            PageRotation.Half -> w - vx to vy
            PageRotation.Clockwise270 -> w - vy to h - vx
        }
        return PdfPoint(x + page.box.left, y + page.box.bottom)
    }

    fun toView(rect: PdfRect): ViewRect {
        val a = toView(PdfPoint(rect.left, rect.bottom))
        val b = toView(PdfPoint(rect.right, rect.top))
        return ViewRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    fun toPdf(rect: ViewRect): PdfRect {
        val a = toPdf(ViewPoint(rect.left, rect.top))
        val b = toPdf(ViewPoint(rect.right, rect.bottom))
        return PdfRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }
}
