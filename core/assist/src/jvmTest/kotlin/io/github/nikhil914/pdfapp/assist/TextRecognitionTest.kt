package io.github.nikhil914.pdfapp.assist

import io.github.nikhil914.pdfapp.domain.NewPage
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Uses the real engine and editor; only the reading itself is a stand-in. */
class TextRecognitionTest {
    private val engine = PdfiumEngine()
    private val pages = KitePageEditor()

    /** Finds the same two words on every page. */
    private class FakeOcr : OcrProvider {
        override val name = "Fake"
        override val sendsDataAway = false
        val sizes = ArrayList<Pair<Int, Int>>()
        var released = 0

        /** Runs before the page with the given number is read, counted from 0. */
        var onRead: suspend (Int) -> Unit = {}

        override suspend fun languages() = listOf("en")

        override suspend fun read(image: RasterImage, pixelsPerPoint: Float, languages: List<String>): RecognizedPage {
            onRead(sizes.size)
            sizes += image.width to image.height
            fun word(text: String, left: Float) = RecognizedWord(
                text,
                ViewRect(left * pixelsPerPoint, 40 * pixelsPerPoint, (left + 60) * pixelsPerPoint, 52 * pixelsPerPoint),
                0.9f,
            )
            return RecognizedPage(listOf(RecognizedLine(listOf(word("secret", 40f), word("harbour", 110f)))))
        }

        override suspend fun release() {
            released++
        }
    }

    private inner class Setup(file: DocumentFile, scope: CoroutineScope) {
        val editor = DocumentEditor(file, KiteAnnotator())
        val ocr = FakeOcr()
        val recognition = TextRecognition(editor, RecognitionTools(ocr, engine, pages), scope)

        suspend fun message(): String =
            withTimeout(30_000) { (recognition.state.first { it is RecognitionState.Finished } as RecognitionState.Finished).message }

        suspend fun texts(): List<String> = texts(editor.current())

        suspend fun rearrange(change: (PagePlan) -> PagePlan) {
            val plan = change(PagePlan.of(pages.inspect(editor.current()).pageSizes))
            editor.replace("Organize pages", plan.toPageMap()) { DocumentFile(pages.arrange(it, plan)) }
        }
    }

    private fun run(make: suspend () -> DocumentFile, block: suspend Setup.() -> Unit) = runBlocking {
        val setup = Setup(make(), this)
        setup.editor.load()
        setup.block()
    }

    private suspend fun texts(file: DocumentFile): List<String> {
        val document = engine.open(file.bytes, file.password)
        return List(document.pageCount) { document.text(it).text.trim() }.also { document.close() }
    }

    /** Pages of 300 by 400 points that hold nothing but a picture. */
    private suspend fun scan(count: Int): DocumentFile {
        val picture = BufferedImage(150, 200, BufferedImage.TYPE_INT_RGB)
        picture.createGraphics().apply {
            color = Color.LIGHT_GRAY
            fillRect(0, 0, 150, 200)
            dispose()
        }
        val png = ByteArrayOutputStream().also { ImageIO.write(picture, "png", it) }.toByteArray()
        val source = SourceId(1)
        val plan = PagePlan.Empty.insert(0, List(count) { NewPage(PageOrigin.Picture(source), PdfPageSize(300f, 400f)) })
        return DocumentFile(pages.arrange(null, plan, mapOf(source to DocumentFile(png))))
    }

    @Test
    fun scannedPagesBecomeSearchableInOneStep() = run({ scan(3) }) {
        val original = editor.state.value.file
        recognition.start()
        assertEquals("Text recognized on 3 pages. You can search and copy it now.", message())
        assertEquals(List(3) { "secret harbour" }, texts())
        assertEquals(List(3) { 833 to 1111 }, ocr.sizes)
        assertEquals(1, ocr.released)
        assertEquals("Recognize text", editor.state.value.undoLabel)
        editor.undo()
        assertSame(original, editor.state.value.file)
        assertFalse(editor.state.value.canUndo)
        recognition.dismiss()
        assertEquals(RecognitionState.Idle, recognition.state.value)
    }

    @Test
    fun wordsThatAreAlreadyTextAreNotAddedAgain() = run({
        DocumentFile(pages.addMark(scan(1), setOf(0), PageMark.TextBox("Stamp", left = 40f, top = 36f, width = 100f)))
    }) {
        recognition.start()
        message()
        val text = texts().single()
        assertTrue("Stamp" in text && "harbour" in text && "secret" !in text, text)
    }

    @Test
    fun aSecondRunChangesNothing() = run({ scan(1) }) {
        recognition.start()
        message()
        val done = editor.state.value.file
        recognition.start()
        assertEquals(RecognitionState.Preparing, recognition.state.value)
        assertEquals("No new text was found.", message())
        assertSame(done, editor.state.value.file)
    }

    @Test
    fun pagesWithTextAreNotRead() = run({
        val plan = PagePlan.Empty.insert(0, listOf(NewPage(PageOrigin.Blank(PagePattern.Blank), PdfPageSize(300f, 400f))))
        DocumentFile(pages.addMark(DocumentFile(pages.arrange(null, plan)), setOf(0), PageMark.TextBox("Typed", left = 40f, top = 36f, width = 100f)))
    }) {
        recognition.start()
        assertEquals("Every page already has text.", message())
        assertEquals(0, ocr.sizes.size)
        assertFalse(editor.state.value.isModified)
    }

    @Test
    fun stoppingKeepsWhatWasRead() = run({ scan(3) }) {
        ocr.onRead = { if (it == 1) recognition.stop() }
        recognition.start()
        assertEquals("Text recognized on 2 pages. You can search and copy it now. 1 page still to do.", message())
        assertEquals(listOf("secret harbour", "secret harbour", ""), texts())
    }

    @Test
    fun stoppingBeforeTheFirstPageLeavesNothingBehind() = run({ scan(1) }) {
        recognition.start()
        recognition.stop()
        assertEquals(RecognitionState.Idle, recognition.state.value)
        assertEquals(0, ocr.sizes.size)
        assertFalse(editor.state.value.isModified)
        recognition.start()
        message()
        assertEquals(listOf("secret harbour"), texts())
    }

    @Test
    fun textFollowsPagesThatMoveMeanwhile() = run({ scan(3) }) {
        ocr.onRead = { page ->
            if (page == 2) {
                // The first page goes to the end, and the second one is turned.
                rearrange { plan -> plan.move(setOf(plan.pages[0].id), 3).rotate(setOf(plan.pages[1].id), 1) }
                rearrange { plan -> plan.insert(0, listOf(NewPage(PageOrigin.Blank(PagePattern.Blank), PdfPageSize(300f, 400f)))) }
            }
        }
        recognition.start()
        assertEquals("Text recognized on 2 pages. You can search and copy it now. 1 page changed meanwhile and was left out.", message())
        assertEquals(listOf("", "", "secret harbour", "secret harbour"), texts())
    }

    @Test
    fun redactedTextDoesNotComeBack() = run({ scan(1) }) {
        ocr.onRead = {
            editor.replace("Redact", clearsHistory = true) {
                DocumentFile(KiteSecurity().redact(it, listOf(RedactionArea(0, PdfRect(30f, 340f, 200f, 370f)))).bytes)
            }
        }
        recognition.start()
        assertTrue("dropped" in message())
        assertEquals(listOf(""), texts())
        assertFalse(editor.state.value.canUndo)
    }

    @Test
    fun failuresAreExplained() = run({ scan(2) }) {
        ocr.onRead = { throw AssistException("The text could not be read.") }
        recognition.start()
        assertEquals("The text could not be read.", message())
        assertEquals(1, ocr.released)
        assertFalse(editor.state.value.isModified)
    }
}
