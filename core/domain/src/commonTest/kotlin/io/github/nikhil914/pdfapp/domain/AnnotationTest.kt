package io.github.nikhil914.pdfapp.domain

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnnotationTest {
    private fun of(shape: AnnotationShape, style: AnnotationStyle = AnnotationStyle(PdfColor.Black, width = 2f)) =
        PdfAnnotation("a", 0, shape, style)

    private val line = AnnotationShape.Ink(listOf((0..10).map { InkPoint(it * 10f, 0f) }, listOf(InkPoint(0f, 50f), InkPoint(100f, 50f))))

    @Test
    fun rubberCutsAStrokeInTwo() {
        val cut = assertNotNull(line.eraseInside(PdfPoint(50f, 0f), 7f))
        assertEquals(3, cut.strokes.size)
        assertEquals(43f, cut.strokes[0].last().x, 0.01f)
        assertEquals(57f, cut.strokes[1].first().x, 0.01f)
        assertEquals(line.strokes[1], cut.strokes[2])
        assertTrue(cut.strokes.flatten().none { hypot(it.x - 50f, it.y) < 6.99f })
        // A segment longer than the rubber is cut too, though none of its points is inside.
        assertEquals(3, line.eraseInside(PdfPoint(50f, 50f), 5f)!!.strokes.size)
        assertSame(line, line.eraseInside(PdfPoint(50f, 25f), 5f))
        assertNull(line.eraseInside(PdfPoint(50f, 25f), 200f))
    }

    @Test
    fun strokeEraserTakesWholeStrokes() {
        assertEquals(1, line.eraseStrokes(PdfPoint(50f, 2f), 3f, 2f)!!.strokes.size)
        assertSame(line, line.eraseStrokes(PdfPoint(50f, 25f), 3f, 2f))
    }

    @Test
    fun tapsFindWhatIsDrawn() {
        val box = of(AnnotationShape.Box(BoxKind.Rectangle, PdfRect(0f, 0f, 100f, 100f)))
        assertTrue(box.isAt(PdfPoint(1f, 50f), 3f))
        assertFalse(box.isAt(PdfPoint(50f, 50f), 3f))
        assertTrue(box.copy(style = box.style.copy(fill = PdfColor.Black)).isAt(PdfPoint(50f, 50f), 3f))
        val arrow = of(AnnotationShape.Line(PdfPoint(0f, 0f), PdfPoint(100f, 100f)))
        assertTrue(arrow.isAt(PdfPoint(52f, 50f), 3f))
        assertFalse(arrow.isAt(PdfPoint(80f, 20f), 3f))
    }

    @Test
    fun movingACalloutKeepsItsTip() {
        val rect = PdfRect(100f, 100f, 200f, 140f)
        val tip = PdfPoint(20f, 20f)
        val moved = AnnotationShape.TextBox(rect, callout = callout(tip, rect)).moved(50f, 10f) as AnnotationShape.TextBox
        assertEquals(tip, moved.callout.first())
        assertEquals(PdfPoint(150f, 130f), moved.callout.last())
    }

    @Test
    fun resizingFillsTheNewFrame() {
        val from = PdfRect(0f, 0f, 100f, 50f)
        val to = PdfRect(10f, 10f, 210f, 35f)
        val ink = (line.resized(from, to) as AnnotationShape.Ink).strokes[1]
        assertEquals(PdfPoint(10f, 35f), PdfPoint(ink[0].x, ink[0].y))
        assertEquals(210f, ink[1].x)
        assertEquals(to, (AnnotationShape.Box(BoxKind.Ellipse, from).resized(from, to) as AnnotationShape.Box).rect)
    }

    /** What is drawn must stay inside the bounds, or a viewer would clip it. */
    @Test
    fun drawingsStayInsideTheirBounds() {
        val rect = PdfRect(10f, 10f, 130f, 60f)
        val shapes = BoxKind.entries.map { AnnotationShape.Box(it, rect) } +
            AnnotationShape.Line(PdfPoint(0f, 0f), PdfPoint(30f, 80f), startArrow = true, endArrow = true) +
            AnnotationShape.Ink(listOf((0..20).map { InkPoint(it * 5f, (it % 3) * 9f, 0.3f + it * 0.03f) })) +
            AnnotationShape.TextBox(rect, callout = callout(PdfPoint(200f, 200f), rect)) +
            PageRotation.entries.flatMap { listOf(AnnotationShape.Note(PdfPoint(50f, 50f), it), AnnotationShape.Stamp(rect, "OK", "x", it)) }
        for (shape in shapes) {
            val drawing = of(shape).copy(contents = "Some words that wrap").drawing()!!
            for (mark in drawing.marks.filterIsInstance<Mark.Path>()) {
                val points = mark.steps.mapNotNull {
                    when (it) {
                        is PathStep.Move -> it.to
                        is PathStep.Line -> it.to
                        is PathStep.Curve -> it.to
                        PathStep.Close -> null
                    }
                }
                val half = if (mark.stroke == null) 0f else mark.width / 2
                val box = drawing.bounds
                assertTrue(
                    points.all { it.x - half >= box.left - 0.01f && it.x + half <= box.right + 0.01f && it.y - half >= box.bottom - 0.01f && it.y + half <= box.top + 0.01f },
                    "$shape leaves $box",
                )
            }
        }
    }

    @Test
    fun textWrapsWithinItsWidth() {
        val lines = wrapText("The quick brown fox\n\nincomprehensibilities", 12f, 60f)
        assertTrue(lines.all { Helvetica.width(it, 12f) <= 60f }, "$lines")
        assertEquals("Thequickbrownfoxincomprehensibilities", lines.joinToString("").replace(" ", ""))
        assertTrue("" in lines)
    }

    @Test
    fun changesRebuildTheSet() {
        fun item(id: String, page: Int = 0) = of(AnnotationShape.Note(PdfPoint(0f, 0f))).copy(id = id, page = page)
        val before = AnnotationSet(listOf(item("a"), item("b"), item("c", 2)))
        val after = AnnotationSet(listOf(item("a"), item("c", 1), item("d")))
        val changes = after.changesFrom(before)
        assertEquals(listOf("d"), changes.added.map { it.id })
        assertEquals(listOf("c"), changes.updated.map { it.id })
        assertEquals(listOf("b"), changes.removed)
        assertEquals(after, changes.applyTo(before))
        assertEquals(listOf(0, 1), before.through(PageMap.identity(3).delete(setOf(1))).items.map { it.page }.distinct())
    }

    @Test
    fun datesRoundTrip() {
        assertEquals("D:20261226192035Z", PdfDate.format(1_798_312_835_000))
        for (time in listOf(0L, 951_782_400_000, 1_798_312_835_000, -1_000)) assertEquals(time, PdfDate.parse(PdfDate.format(time)))
        assertEquals(1_798_312_835_000, PdfDate.parse("D:20261227005035+05'30'"))
        assertEquals(PdfDate.parse("D:20260101000000Z"), PdfDate.parse("2026"))
        assertNull(PdfDate.parse("yesterday"))
        assertEquals("2026-12-26 19:20 UTC", PdfDate.readable(1_798_312_835_000))
    }

    @Test
    fun coloursReadAndWriteHex() {
        assertEquals("#0A0B0C", PdfColor(0x0A0B0C).toHex())
        assertEquals(PdfColor(0x0A0B0C), PdfColor.parse("#0a0b0c"))
        assertNull(PdfColor.parse("red"))
    }
}
