package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class CoordinateMapperTest {
    private val box = PdfRect(20f, 10f, 220f, 310f)

    private fun assertClose(expected: ViewPoint, actual: ViewPoint) {
        assertEquals(expected.x, actual.x, 0.01f)
        assertEquals(expected.y, actual.y, 0.01f)
    }

    @Test
    fun topLeftOfTheUnrotatedPageGoesToTheCornerItsRotationPutsItIn() {
        val corner = PdfPoint(20f, 310f)
        val expected = mapOf(
            PageRotation.None to ViewPoint(0f, 0f),
            PageRotation.Clockwise90 to ViewPoint(300f, 0f),
            PageRotation.Half to ViewPoint(200f, 300f),
            PageRotation.Clockwise270 to ViewPoint(0f, 200f),
        )
        for ((rotation, point) in expected) {
            assertClose(point, CoordinateMapper(PageGeometry(box, rotation), 1f).toView(corner))
        }
    }

    @Test
    fun roundTripsAtEveryRotationAndZoom() {
        val points = listOf(PdfPoint(20f, 10f), PdfPoint(220f, 310f), PdfPoint(57.5f, 123.25f))
        for (rotation in PageRotation.entries) {
            for (scale in listOf(0.25f, 1f, 1.5f, 8f)) {
                val mapper = CoordinateMapper(PageGeometry(box, rotation), scale)
                for (point in points) {
                    val back = mapper.toPdf(mapper.toView(point))
                    assertEquals(point.x, back.x, 0.01f, "$rotation x$scale")
                    assertEquals(point.y, back.y, 0.01f, "$rotation x$scale")
                }
            }
        }
    }

    @Test
    fun rectanglesStayNormalizedAndInsideThePage() {
        val rect = PdfRect(40f, 50f, 90f, 70f)
        for (rotation in PageRotation.entries) {
            val geometry = PageGeometry(box, rotation)
            val view = CoordinateMapper(geometry, 2f).toView(rect)
            val (w, h) = if (rotation.swapsAxes) 40f to 100f else 100f to 40f
            assertEquals(w, view.width, 0.01f)
            assertEquals(h, view.height, 0.01f)
            assertEquals(true, view.left >= 0 && view.right <= geometry.displaySize.width * 2)
            assertEquals(true, view.top >= 0 && view.bottom <= geometry.displaySize.height * 2)
            val back = CoordinateMapper(geometry, 2f).toPdf(view)
            assertEquals(rect.left, back.left, 0.01f)
            assertEquals(rect.top, back.top, 0.01f)
        }
    }
}
