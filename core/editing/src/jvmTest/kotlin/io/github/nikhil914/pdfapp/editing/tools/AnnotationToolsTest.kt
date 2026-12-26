package io.github.nikhil914.pdfapp.editing.tools

import io.github.nikhil914.pdfapp.domain.*
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnnotationToolsTest {
    private class Bench(rotation: PageRotation = PageRotation.None, refusal: String? = null, inFile: List<PdfAnnotation> = emptyList()) {
        val geometry = PageGeometry(PdfRect(0f, 0f, 600f, 800f), rotation)
        val editor = DocumentEditor(
            DocumentFile(ByteArray(0)),
            object : PdfAnnotator {
                override suspend fun read(file: DocumentFile) = FileAnnotations(
                    AnnotationSet(inFile), inFile.withIndex().associate { it.value.id to listOf(it.index) }, refusal,
                )

                override suspend fun write(file: DocumentFile, changes: AnnotationChanges) = file
            },
        ).also { runBlocking { it.load() } }
        var clock = 0L
        private var ids = 0
        val tools = AnnotationTools(editor, { clock }, { "id${ids++}" }, { "26 Dec 2026" }, ToolSettings(author = "Asha"))
        val items get() = editor.state.value.annotations.items

        fun at(x: Float, y: Float, pressure: Float = 1f) = PagePosition(0, PdfPoint(x, y), geometry, pressure)

        fun stroke(vararg points: Pair<Float, Float>, constrain: Boolean = false): Boolean {
            val taken = tools.press(at(points[0].first, points[0].second), 4f)
            for ((x, y) in points.drop(1)) tools.drag(at(x, y), constrain)
            tools.release()
            return taken
        }

        fun use(tool: Tool, vararg points: Pair<Float, Float>, constrain: Boolean = false) {
            tools.choose(tool)
            stroke(*points, constrain = constrain)
        }
    }

    @Test
    fun strokesDrawnTogetherFormOneDrawingAndUndoOneByOne() = with(Bench()) {
        tools.choose(Tool.Pen)
        stroke(10f to 10f, 50f to 50f, 90f to 10f)
        clock += 500
        stroke(10f to 100f, 50f to 100f)
        clock += 5_000
        stroke(10f to 200f, 50f to 200f)
        assertEquals(listOf(2, 1), items.map { (it.shape as AnnotationShape.Ink).strokes.size })
        editor.undo()
        editor.undo()
        assertEquals(listOf(1), items.map { (it.shape as AnnotationShape.Ink).strokes.size })
        assertEquals("Asha", items[0].author)
    }

    @Test
    fun shapesFollowTheDragAndStayOnThePage() = with(Bench()) {
        use(Tool.Rectangle, 500f to 700f, 900f to 900f)
        assertEquals(PdfRect(500f, 700f, 600f, 800f), (items[0].shape as AnnotationShape.Box).rect)
        use(Tool.Ellipse, 100f to 100f, 160f to 120f, constrain = true)
        assertEquals(PdfRect(100f, 100f, 160f, 160f), (items[1].shape as AnnotationShape.Box).rect)
        use(Tool.Arrow, 0f to 0f, 100f to 90f, constrain = true)
        val arrow = items[2].shape as AnnotationShape.Line
        assertEquals(arrow.end.x, arrow.end.y, 0.01f)
        use(Tool.Rectangle, 10f to 10f)
        assertEquals(3, items.size, "a tap must not leave an empty shape")
    }

    @Test
    fun rubbingOutIsOneStep() = with(Bench()) {
        use(Tool.Pen, 0f to 100f, 200f to 100f)
        tools.choose(Tool.Eraser)
        tools.press(at(50f, 100f), 4f)
        tools.drag(at(150f, 100f))
        assertEquals(1, tools.state.value.changing.size)
        assertEquals(1, (items[0].shape as AnnotationShape.Ink).strokes.size, "nothing changes before release")
        tools.release()
        assertEquals(3, (items[0].shape as AnnotationShape.Ink).strokes.size)
        editor.undo()
        assertEquals(1, (items[0].shape as AnnotationShape.Ink).strokes.size)
        tools.change(tools.state.value.settings.copy(eraseWholeStrokes = true))
        stroke(50f to 100f, 60f to 100f)
        assertTrue(items.isEmpty())
        editor.undo()
        assertEquals(1, items.size)
    }

    @Test
    fun selectingMovingAndResizing() = with(Bench()) {
        use(Tool.Rectangle, 100f to 100f, 200f to 150f)
        tools.choose(null)
        assertFalse(stroke(150f to 125f, 160f to 125f), "an unselected shape must let the page scroll")
        assertFalse(tools.tap(at(150f, 125f), 4f))
        assertTrue(tools.tap(at(100f, 125f), 4f))
        assertTrue(stroke(150f to 125f, 160f to 135f))
        assertEquals(PdfRect(110f, 110f, 210f, 160f), (items[0].shape as AnnotationShape.Box).rect)
        stroke(210f to 160f, 310f to 260f)
        assertEquals(PdfRect(110f, 110f, 310f, 260f), (items[0].shape as AnnotationShape.Box).rect)
        stroke(150f to 150f, 5_000f to 150f)
        assertEquals(600f, (items[0].shape as AnnotationShape.Box).rect.right)
        repeat(3) { editor.undo() }
        assertEquals(PdfRect(100f, 100f, 200f, 150f), (items[0].shape as AnnotationShape.Box).rect)
        tools.delete(items[0].id)
        assertNull(tools.state.value.selected)
    }

    @Test
    fun aPinchDropsTheHalfDrawnStroke() = with(Bench()) {
        tools.choose(Tool.Pen)
        tools.press(at(10f, 10f), 4f)
        tools.drag(at(50f, 50f))
        assertNotNull(tools.state.value.drawing)
        tools.cancel()
        tools.release()
        assertTrue(items.isEmpty())
        assertFalse(editor.state.value.canUndo)
    }

    @Test
    fun textBoxesGrowWithTheirWords() = with(Bench()) {
        use(Tool.Text, 100f to 700f)
        assertTrue(items.isEmpty())
        tools.submitText("One line")
        val first = (items[0].shape as AnnotationShape.TextBox).rect
        assertEquals(700f, first.top)
        tools.editText(items[0])
        tools.submitText("Many words that need more than one line to be shown in full")
        val second = (items[0].shape as AnnotationShape.TextBox).rect
        assertEquals(first.top, second.top)
        assertTrue(second.height > first.height * 1.5f)
        val shown = items[0].drawing()!!.marks.filterIsInstance<Mark.Text>().joinToString(" ") { it.text }
        assertEquals("Many words that need more than one line to be shown in full", shown)
        use(Tool.Text, 100f to 600f)
        tools.submitText("  ")
        assertEquals(1, items.size)
    }

    @Test
    fun stampsCarryNameAndDateUprightOnATurnedPage() {
        for (rotation in PageRotation.entries) with(Bench(rotation)) {
            tools.change(tools.state.value.settings.copy(stamp = StampChoice("SEEN", PdfColor(0xFF0000), signed = true)))
            use(Tool.Stamp, 300f to 400f)
            val stamp = items[0].shape as AnnotationShape.Stamp
            assertEquals("Asha, 26 Dec 2026", stamp.subtitle)
            assertEquals(PdfColor(0xFF0000), items[0].style.color)
            val view = CoordinateMapper(geometry, 1f).toView(stamp.rect)
            assertTrue(view.width > view.height, "$rotation")
            assertEquals(300f, (stamp.rect.left + stamp.rect.right) / 2, 0.01f)
            assertEquals(items[0].id, tools.state.value.selected)
            assertNull(tools.state.value.tool)
        }
    }

    @Test
    fun marksEachPageOfASelectionInOneStep() = with(Bench()) {
        val line = PdfRect(10f, 10f, 100f, 20f)
        tools.mark(MarkupKind.Highlight, listOf(Triple(0, geometry, listOf(line, line)), Triple(1, geometry, listOf(line)), Triple(2, geometry, emptyList())))
        assertEquals(listOf(0, 1), items.map { it.page })
        editor.undo()
        assertTrue(items.isEmpty())
    }

    @Test
    fun repliesAndStylesAreUndoable() = with(Bench()) {
        use(Tool.Note, 100f to 100f)
        tools.submitText("Is this right?")
        val id = items[0].id
        tools.reply(id, "Yes")
        tools.reply(id, "  ")
        assertEquals(listOf("Yes"), items[0].replies.map { it.text })
        tools.select(id)
        val before = items[0].style
        for (step in 1..5) tools.setStyle("opacity") { it.copy(opacity = 1f - step / 10f) }
        assertEquals(0.5f, items[0].style.opacity)
        editor.undo()
        assertEquals(before, items[0].style)
        editor.undo()
        assertTrue(items[0].replies.isEmpty())
    }

    @Test
    fun aDocumentThatForbidsCommentsIsLeftAlone() = with(Bench(refusal = "No")) {
        tools.choose(Tool.Pen)
        assertFalse(stroke(10f to 10f, 50f to 50f))
        assertTrue(items.isEmpty())
    }

    @Test
    fun onlyWhatDiffersFromTheFileIsDrawnOnTop() {
        val style = AnnotationStyle(PdfColor.Black, width = 2f)
        val inFile = listOf("a", "b", "c").map {
            PdfAnnotation(it, 0, AnnotationShape.Box(BoxKind.Rectangle, PdfRect(100f, 100f, 200f, 200f)), style)
        }
        with(Bench(inFile = inFile)) {
            fun now() = overlay(editor.state.value, tools.state.value)
            assertEquals(Overlay(), now())
            tools.setComment("a", "A remark does not change the look")
            assertEquals(Overlay(), now())
            tools.select("b")
            tools.press(at(150f, 150f), 4f)
            tools.drag(at(160f, 150f))
            assertEquals(mapOf(0 to setOf(1)), now().hidden)
            assertEquals(listOf("b"), now().items[0]!!.map { it.id })
            tools.release()
            tools.delete("c")
            assertEquals(mapOf(0 to setOf(1, 2)), now().hidden)
            repeat(2) { editor.undo() }
            assertEquals(Overlay(), now())
        }
    }

    @Test
    fun settingsSurviveARestart() {
        val settings = ToolSettings("Asha", mapOf(Tool.Pen to AnnotationStyle(PdfColor(1), 0.5f)), ownStamps = listOf(StampChoice("MINE", PdfColor(2))))
        assertEquals(settings, toolSettingsFrom(settings.toJson()))
        assertNull(toolSettingsFrom("{"))
        assertNull(toolSettingsFrom(null))
    }
}
