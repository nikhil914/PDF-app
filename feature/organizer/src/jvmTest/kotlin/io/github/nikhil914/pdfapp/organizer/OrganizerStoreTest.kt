package io.github.nikhil914.pdfapp.organizer

import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PageSplit
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the store on the real engines. */
class OrganizerStoreTest {
    private val engine = PdfiumEngine()
    private val editor = KitePageEditor()

    private class FakeHost(var file: DocumentFile) : OrganizerHost {
        var picks = emptyList<OrganizerFile>()
        val exported = ArrayList<OrganizerFile>()
        val replaced = ArrayList<Pair<String, PageMap?>>()

        override suspend fun current() = file

        override suspend fun replace(label: String, pages: PageMap?, change: suspend (DocumentFile) -> ByteArray) {
            file = DocumentFile(change(file), file.password)
            replaced += label to pages
        }

        override suspend fun pick(kind: FileKind) = picks

        override suspend fun export(files: List<OrganizerFile>): Boolean = exported.addAll(files)

        override fun today() = "26 Dec 2026"
    }

    private inner class Fixture(val scope: CoroutineScope, val host: FakeHost, val store: OrganizerStore) {
        val state get() = store.state.value

        suspend fun idle() = withTimeout(20_000) { store.state.first { it.busy == null } }

        fun ids(vararg positions: Int) = positions.map { state.plan.pages[it].id }

        fun select(vararg positions: Int) = ids(*positions).forEach(store::toggle)

        suspend fun headings(bytes: ByteArray) = engine.open(bytes).let { document ->
            try {
                List(document.pageCount) { Regex("Page (\\d)").find(document.text(it).text)?.groupValues?.get(1)?.toInt() }
            } finally {
                document.close()
            }
        }
    }

    private fun organize(newFile: Boolean = false, block: suspend Fixture.() -> Unit) = runBlocking {
        val bytes = sample("sample.pdf")
        val document = if (newFile) null else engine.open(bytes)
        val job = Job(coroutineContext[Job])
        val scope = CoroutineScope(coroutineContext + job)
        val host = FakeHost(DocumentFile(bytes))
        val fixture = Fixture(scope, host, OrganizerStore(document, "Sample", engine, editor, host, scope))
        fixture.idle()
        fixture.block()
        fixture.store.close()
        document?.close()
        job.cancel()
    }

    private fun sample(name: String) = checkNotNull(javaClass.getResourceAsStream("/$name")).use { it.readBytes() }

    @Test
    fun writesThePlanOnceAndReportsWhereThePagesWent() = organize {
        select(1)
        store.delete()
        select(0)
        store.move(state.selection, 3)
        assertTrue(host.replaced.isEmpty())
        store.apply()
        idle()
        assertTrue(state.finished)
        assertEquals(listOf<Int?>(3, 4, 1), headings(host.file.bytes))
        val (label, map) = host.replaced.single()
        assertEquals("Organize pages", label)
        assertEquals(listOf(2, null, 0, 1), List(4) { assertNotNull(map).currentIndexOf(it) })
    }

    @Test
    fun closesWithoutTouchingTheDocumentWhenNothingChanged() = organize {
        select(0)
        store.rotate(1)
        store.undo()
        store.apply()
        idle()
        assertTrue(state.finished)
        assertTrue(host.replaced.isEmpty())
    }

    @Test
    fun undoKeepsOnlySelectedPagesThatExist() = organize {
        select(0)
        store.duplicate()
        store.selectAll()
        store.undo()
        assertEquals(4, state.selection.size)
        assertFalse(state.history.canUndo)
        store.redo()
        assertEquals(5, state.plan.size)
    }

    @Test
    fun selectsARange() = organize {
        store.toggle(ids(3).single())
        store.selectTo(ids(1).single())
        assertEquals(ids(1, 2, 3).toSet(), state.selection)
    }

    @Test
    fun refusesToDeleteEveryPage() = organize {
        store.selectAll()
        store.delete()
        assertEquals(4, state.plan.size)
        withTimeout(20_000) { store.state.first { it.message != null } }
    }

    @Test
    fun insertsAfterTheSelectionAndSelectsWhatIsNew() = organize {
        select(1)
        store.insertBlank(PagePattern.Grid)
        assertEquals(ids(2).toSet(), state.selection)
        assertEquals(state.plan.pages[1].displaySize, state.plan.pages[2].size)
        host.picks = listOf(OrganizerFile("again.pdf", sample("sample.pdf")))
        store.insertFiles(FileKind.Pdf)
        idle()
        assertEquals(ids(3, 4, 5, 6).toSet(), state.selection)
        store.apply()
        idle()
        assertEquals(listOf(1, 2, null, 1, 2, 3, 4, 3, 4), headings(host.file.bytes))
    }

    @Test
    fun asksForThePasswordOfAnAddedFile() = organize {
        host.picks = listOf(OrganizerFile("locked.pdf", sample("encrypted.pdf")))
        store.insertFiles(FileKind.Pdf)
        val first = withTimeout(20_000) { store.state.first { it.password != null } }.password
        assertEquals(PasswordPrompt("locked.pdf", wrong = false), first)
        store.answerPassword("nope")
        withTimeout(20_000) { store.state.first { it.password?.wrong == true } }
        store.answerPassword("secret")
        idle()
        assertNull(state.password)
        assertTrue(state.plan.size > 4)

        val before = state.plan.size
        store.insertFiles(FileKind.Pdf)
        withTimeout(20_000) { store.state.first { it.password != null } }
        store.answerPassword(null)
        idle()
        assertEquals(before, state.plan.size)
    }

    @Test
    fun makesANewFileFromPicturesAndPdfs() = organize(newFile = true) {
        store.apply()
        idle()
        assertFalse(state.finished)
        store.dismissMessage()
        val image = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        host.picks = listOf(OrganizerFile("a.png", image), OrganizerFile("b.txt", "text".encodeToByteArray()))
        store.insertFiles(FileKind.Image)
        idle()
        assertTrue("b.txt" in state.message.orEmpty())
        assertEquals(PdfPageSize(842f, 595f), state.plan.pages.single().size)
        assertEquals(1, state.sources.getValue(SourceId(1)).pageCount)
        store.apply()
        idle()
        assertTrue(state.finished)
        assertEquals("Sample.pdf", host.exported.single().name)
        assertEquals(listOf<Int?>(null), headings(host.exported.single().bytes))
    }

    @Test
    fun splitsAndExtractsThePlannedPages() = organize {
        store.move(ids(3).toSet(), 0)
        store.split(PageSplit.every(3, 4))
        idle()
        assertEquals(listOf("Sample - pages 1-3.pdf", "Sample - page 4.pdf"), host.exported.map { it.name })
        assertEquals(listOf(listOf<Int?>(4, 1, 2), listOf<Int?>(3)), host.exported.map { headings(it.bytes) })
        host.exported.clear()
        select(1)
        store.extract()
        idle()
        assertEquals(listOf<Int?>(1), headings(host.exported.single().bytes))
        assertTrue(host.replaced.isEmpty())
    }

    @Test
    fun marksTheSelectedPagesInTheirNewPlace() = organize {
        store.move(ids(3).toSet(), 0)
        select(0)
        store.addMark("Watermark", PageMark.Watermark("Draft"))
        idle()
        assertEquals("Watermark", host.replaced.single().first)
        assertEquals(3, host.replaced.single().second?.currentIndexOf(2))
        assertEquals(listOf(0), editor.marks(host.file).single().pages)
    }

    @Test
    fun changesATextBoxAfterItsPageMoved() = runBlocking {
        val marked = editor.addMark(DocumentFile(sample("sample.pdf")), setOf(2), PageMark.TextBox("Old", 50f, 50f, 100f))
        val document = engine.open(marked)
        val job = Job(coroutineContext[Job])
        val host = FakeHost(DocumentFile(marked))
        val store = OrganizerStore(document, "Sample", engine, editor, host, CoroutineScope(coroutineContext + job))
        withTimeout(20_000) { store.state.first { it.busy == null } }
        store.move(setOf(store.state.value.plan.pages[2].id), 0)
        val old = store.state.value.marks.single()
        store.changeMark("Edit text", old, assertNotNull(old.textBox).copy(text = "New"))
        withTimeout(20_000) { store.state.first { it.finished } }
        val mark = editor.marks(host.file).single()
        assertEquals(listOf(0), mark.pages)
        assertEquals("New", mark.textBox?.text)
        store.close()
        document.close()
        job.cancel()
        Unit
    }

    @Test
    fun explainsWhatWentWrongAndChangesNothing() = organize {
        store.addMark("Watermark", PageMark.Watermark("日本"))
        idle()
        assertTrue("日" in state.message.orEmpty())
        assertFalse(state.finished)
        assertTrue(host.replaced.isEmpty())
    }

    @Test
    fun previewsAMarkOnOnePage() = organize {
        val page = store.singlePage(2)
        engine.open(page.bytes).let { file ->
            assertEquals(1, file.pageCount)
            assertTrue("Page 3" in file.text(0).text)
            file.close()
        }
        val plain = store.preview(page, null, 400)
        val marked = store.preview(page, PageMark.TextBox("Zebra", 50f, 300f, 100f), 400)
        assertEquals(400, maxOf(plain.width, plain.height))
        assertEquals(plain.width to plain.height, marked.width to marked.height)
        assertFalse(plain.rgba.contentEquals(marked.rgba))
    }

    @Test
    fun draggingTheCropFrameKeepsItOnThePage() {
        val frame = CropFrame(PdfPageSize(400f, 600f))
        val corner = assertNotNull(frame.grip(398f, 595f, 12f))
        assertEquals(CropGrip(left = false, top = false, right = true, bottom = true), corner)
        val smaller = frame.drag(corner, -100f, -200f)
        assertEquals(PageMargins(right = 100f, bottom = 200f), smaller.margins)
        val inside = assertNotNull(smaller.grip(150f, 200f, 12f))
        assertTrue(inside.isInside)
        assertEquals(PageMargins(left = 100f, bottom = 200f), smaller.drag(inside, 500f, -5f).margins)
        val edge = assertNotNull(frame.grip(0f, 300f, 12f))
        assertEquals(400f - PageMargins.MIN_VISIBLE, frame.drag(edge, 1000f, 0f).margins.left)
        assertNull(smaller.grip(350f, 200f, 12f))
    }
}
