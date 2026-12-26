package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.*
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KiteEngine
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KiteAnnotatorTest {
    private val annotator = KiteAnnotator()
    private val engine = PdfiumEngine()
    private val sample = DocumentFile(resource("sample.pdf"))
    private val red = AnnotationStyle(PdfColor(0xE00000), width = 3f)

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.use { it.readBytes() }

    private fun annotation(id: String, shape: AnnotationShape, page: Int = 0, style: AnnotationStyle = red, contents: String = "") =
        // Text marks and notes have no line width to store.
        PdfAnnotation(id, page, shape, if (shape is AnnotationShape.Markup || shape is AnnotationShape.Note) style.copy(width = 1f) else style, contents, "Asha Rao", 1_798_312_835_000, 1_798_312_836_000)

    private val everyShape = listOf(
        annotation("highlight", AnnotationShape.Markup(MarkupKind.Highlight, listOf(PdfQuad.of(PdfRect(20f, 560f, 120f, 580f)))), style = AnnotationStyle(PdfColor(0xFFE600), 0.5f)),
        annotation("underline", AnnotationShape.Markup(MarkupKind.Underline, listOf(PdfQuad.of(PdfRect(20f, 530f, 120f, 550f))))),
        annotation("squiggly", AnnotationShape.Markup(MarkupKind.Squiggly, listOf(PdfQuad.of(PdfRect(20f, 500f, 120f, 520f))))),
        annotation("strikeout", AnnotationShape.Markup(MarkupKind.StrikeOut, listOf(PdfQuad.of(PdfRect(20f, 470f, 120f, 490f))))),
        annotation("ink", AnnotationShape.Ink(listOf(listOf(InkPoint(150f, 560f), InkPoint(180f, 580f), InkPoint(210f, 560f)), listOf(InkPoint(150f, 550f))))),
        annotation("pen", AnnotationShape.Ink(listOf(listOf(InkPoint(150f, 520f, 0.2f), InkPoint(180f, 540f, 0.6f), InkPoint(210f, 520f, 1f)))), style = red.copy(width = 8f)),
        annotation("brush", AnnotationShape.Ink(listOf(listOf(InkPoint(150f, 500f), InkPoint(210f, 500f))), highlighter = true), style = AnnotationStyle(PdfColor(0x80FF80), 0.6f, 14f)),
        annotation("line", AnnotationShape.Line(PdfPoint(230f, 580f), PdfPoint(290f, 580f))),
        annotation("arrow", AnnotationShape.Line(PdfPoint(230f, 555f), PdfPoint(290f, 555f), endArrow = true)),
        annotation("rectangle", AnnotationShape.Box(BoxKind.Rectangle, PdfRect(230f, 500f, 290f, 535f)), style = red.copy(fill = PdfColor(0xFFF0F0))),
        annotation("ellipse", AnnotationShape.Box(BoxKind.Ellipse, PdfRect(310f, 550f, 380f, 590f))),
        annotation("cloud", AnnotationShape.Box(BoxKind.Cloud, PdfRect(310f, 480f, 390f, 540f))),
        annotation("text", AnnotationShape.TextBox(PdfRect(20f, 400f, 140f, 450f), 12f, PdfColor(0x0000C0)), style = red.copy(width = 1f), contents = "Café costs €5 and wraps on to the next line"),
        annotation("callout", AnnotationShape.TextBox(PdfRect(220f, 400f, 330f, 440f), callout = callout(PdfPoint(170f, 380f), PdfRect(220f, 400f, 330f, 440f))), style = red.copy(width = 1f, fill = PdfColor(0xFFFFE0)), contents = "Look here"),
        annotation("note", AnnotationShape.Note(PdfPoint(350f, 440f)), style = AnnotationStyle(PdfColor(0xFFE633)), contents = "नमस्ते"),
        annotation("stamp", AnnotationShape.Stamp(PdfRect(20f, 330f, 160f, 380f), "APPROVED", "Asha Rao, 26 Dec 2026"), style = AnnotationStyle(PdfColor(0x1A7F37))),
    )

    private suspend fun picture(file: DocumentFile, page: Int = 0, name: String? = null): RasterImage {
        val document = engine.open(file.bytes, file.password)
        val size = document.geometry(page).displaySize
        val image = document.render(page, (size.width * 2).toInt(), (size.height * 2).toInt())
        document.close()
        if (name != null) {
            val out = java.awt.image.BufferedImage(image.width, image.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
            for (y in 0 until image.height) for (x in 0 until image.width) out.setRGB(x, y, image.color(x, y))
            val folder = java.io.File("build/pictures").apply { mkdirs() }
            javax.imageio.ImageIO.write(out, "png", folder.resolve("$name.png"))
        }
        return image
    }

    private fun RasterImage.color(x: Int, y: Int): Int {
        val at = (y * width + x) * 4
        return (rgba[at].toInt() and 255 shl 16) or (rgba[at + 1].toInt() and 255 shl 8) or (rgba[at + 2].toInt() and 255)
    }

    private fun RasterImage.near(x: Float, y: Float, color: Int): Boolean {
        val found = color(x.toInt(), y.toInt())
        return listOf(16, 8, 0).all { abs((found shr it and 255) - (color shr it and 255)) < 40 }
    }

    @Test
    fun everyShapeComesBackAsItWasWritten() = runBlocking {
        val file = annotator.write(sample, AnnotationChanges(added = everyShape))
        val read = annotator.read(file)
        assertNull(read.refusal)
        assertEquals(everyShape.map { it.id }, read.annotations.items.map { it.id })
        for ((expected, actual) in everyShape.zip(read.annotations.items)) assertEquals(expected, actual)
        // Appending must leave the original untouched, or it would break signatures.
        assertContentEquals(sample.bytes, file.bytes.copyOf(sample.bytes.size))
    }

    @Test
    fun pdfiumDrawsEveryShape() = runBlocking {
        val before = picture(sample)
        for (annotation in everyShape) {
            val image = picture(annotator.write(sample, AnnotationChanges(added = listOf(annotation))))
            val area = annotation.bounds
            var inside = 0
            var outside = 0
            for (y in 0 until image.height) for (x in 0 until image.width) {
                if (image.color(x, y) == before.color(x, y)) continue
                val point = PdfPoint(x / 2f, 600 - y / 2f)
                if (point.x in area.left - 1..area.right + 1 && point.y in area.bottom - 1..area.top + 1) inside++ else outside++
            }
            assertTrue(inside > 50, "${annotation.id} is not drawn")
            assertEquals(0, outside, "${annotation.id} is drawn outside its bounds")
        }
        picture(annotator.write(sample, AnnotationChanges(added = everyShape)), name = "every-shape")
        Unit
    }

    @Test
    fun textStaysUprightOnATurnedPage() = runBlocking {
        val turn = PageRotation.Clockwise90
        val stamp = annotation("stamp", AnnotationShape.Stamp(PdfRect(100f, 100f, 160f, 300f), "DRAFT", "today", turn), page = 1)
        val note = annotation("note", AnnotationShape.Note(PdfPoint(200f, 100f), turn), page = 1)
        val text = annotation("text", AnnotationShape.TextBox(PdfRect(250f, 100f, 300f, 300f), turn = turn), page = 1, contents = "Upright text")
        val file = annotator.write(sample, AnnotationChanges(added = listOf(stamp, note, text)))
        assertEquals(listOf(stamp, note, text), annotator.read(file).annotations.items)
        val image = picture(file, page = 1, name = "turned")
        // The stamp is 200 wide and 60 high as displayed: its frame has long level edges.
        val mapper = CoordinateMapper(PageGeometry(PdfRect(0f, 0f, 400f, 600f), turn), 2f)
        val view = mapper.toView(PdfRect(100f, 100f, 160f, 300f))
        assertTrue(view.width > view.height)
        assertTrue(image.near((view.left + view.right) / 2, view.top + 3, 0xE00000), "the frame is not where it belongs")
    }

    @Test
    fun editsMovesRepliesAndDeletes() = runBlocking {
        val first = annotator.write(sample, AnnotationChanges(added = everyShape))
        val stored = annotator.read(first).annotations
        val note = stored["note"]!!.copy(replies = listOf(AnnotationReply("r1", "Ben", "Agreed", 1_798_312_900_000), AnnotationReply("r2", "Asha", "Thanks", 1_798_312_901_000)))
        val box = stored["rectangle"]!!.let { it.copy(shape = it.shape.moved(0f, -300f), style = it.style.copy(color = PdfColor(0x0000FF))) }
        val moved = stored["ink"]!!.copy(page = 2)
        val second = annotator.write(first, AnnotationChanges(updated = listOf(note, box, moved), removed = listOf("cloud")))
        val read = annotator.read(second)
        assertEquals(note, read.annotations["note"])
        assertEquals(box, read.annotations["rectangle"])
        assertEquals(moved, read.annotations["ink"])
        assertNull(read.annotations["cloud"])
        assertEquals(everyShape.size - 1, read.annotations.items.size)
        assertEquals(3, read.positions["note"]!!.size)

        val third = annotator.write(second, AnnotationChanges(updated = listOf(note.copy(replies = listOf(note.replies[1].copy(text = "Done"))))))
        assertEquals(listOf("Done"), annotator.read(third).annotations["note"]!!.replies.map { it.text })
        val fourth = annotator.write(third, AnnotationChanges(removed = listOf("note")))
        assertNull(annotator.read(fourth).annotations["note"])
        val blank = picture(annotator.write(fourth, AnnotationChanges(removed = annotator.read(fourth).annotations.items.map { it.id })))
        assertContentEquals(picture(sample).rgba, blank.rgba)
    }

    @Test
    fun writesIntoProtectedFiles() = runBlocking {
        val locked = DocumentFile(resource("encrypted.pdf"), "secret")
        val note = annotation("note", AnnotationShape.Note(PdfPoint(100f, 500f)), contents = "A private remark")
        val file = annotator.write(locked, AnnotationChanges(added = listOf(note)))
        assertEquals("secret", file.password)
        assertEquals(listOf(note), annotator.read(file).annotations.items)
        assertTrue("A private remark" !in file.bytes.toString(Charsets.ISO_8859_1), "the comment is readable without the password")
        picture(file)
        Unit
    }

    @Test
    fun refusesWhatItCannotRead() = runBlocking {
        assertFailsWith<PdfEditException> { annotator.read(DocumentFile("nothing".encodeToByteArray())) }
        assertFailsWith<PdfEditException> { annotator.read(DocumentFile(resource("encrypted.pdf"), "wrong")) }
        assertEquals(sample, annotator.write(sample, AnnotationChanges()))
    }

    @Test
    fun drawsLettersTheStandardFontsLack() = runBlocking {
        val asked = ArrayList<String>()
        val square = listOf(PdfPoint(0f, 0f), PdfPoint(0f, 10f), PdfPoint(60f, 10f), PdfPoint(60f, 0f))
        val drawing = KiteAnnotator { text, _, _ ->
            asked += text
            listOf(PathStep.Move(square[0])) + square.drop(1).map(PathStep::Line) + PathStep.Close
        }
        val text = annotation("text", AnnotationShape.TextBox(PdfRect(20f, 400f, 140f, 430f)), style = red.copy(width = 0f), contents = "नमस्ते")
        val image = picture(drawing.write(sample, AnnotationChanges(added = listOf(text))))
        assertEquals(listOf("नमस्ते"), asked)
        assertTrue(image.near(2 * 40f, 2 * (600 - 420f), 0x000000))
    }

    @Test
    fun hiddenAnnotationsAreLeftOutUntilShownAgain() = runBlocking {
        val file = annotator.write(sample, AnnotationChanges(added = everyShape))
        val positions = annotator.read(file).positions.values.flatten().toSet()
        for (engine in listOf(engine, KiteEngine())) {
            val document = engine.open(file.bytes)
            suspend fun draw() = document.render(0, 400, 600).rgba
            val all = draw()
            document.hideAnnotations(0, positions)
            val none = draw()
            val clean = engine.open(sample.bytes)
            assertContentEquals(clean.render(0, 400, 600).rgba, none)
            document.hideAnnotations(0, emptySet())
            assertContentEquals(all, draw())
            clean.close()
            document.close()
        }
    }
}
