package io.github.nikhil914.pdfapp.editing

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfEditException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private class FakeAnnotator(private val stored: AnnotationSet = AnnotationSet(), var refusal: String? = null) : PdfAnnotator {
    private val inside = HashMap<DocumentFile, FileAnnotations>()

    override suspend fun read(file: DocumentFile): FileAnnotations =
        inside[file] ?: FileAnnotations(stored, refusal = refusal)

    override suspend fun write(file: DocumentFile, changes: AnnotationChanges): DocumentFile {
        val next = DocumentFile(file.bytes + changes.added.joinToString("") { "+${it.id}" }.encodeToByteArray(), file.password)
        inside[next] = FileAnnotations(changes.applyTo(read(file).annotations))
        return next
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentEditorTest {
    private val file = DocumentFile("file".encodeToByteArray())
    private val annotator = FakeAnnotator()

    private fun note(id: String, contents: String = "", page: Int = 0) =
        PdfAnnotation(id, page, AnnotationShape.Note(PdfPoint(0f, 0f)), AnnotationStyle(PdfColor.Black), contents)

    private fun add(annotation: PdfAnnotation) = EditAnnotations("Add note", listOf(AnnotationChange(null, annotation)))

    private suspend fun editor(saved: Boolean = true, historyBytes: Long = 1_000) =
        DocumentEditor(file, annotator, historyBytes, saved).also { it.load() }

    private val DocumentEditor.ids get() = state.value.annotations.items.map { it.id }

    private fun DocumentFile.text() = bytes.decodeToString()

    @Test
    fun undoesAndRedoesAnnotations() = runTest {
        val editor = editor()
        assertTrue(editor.execute(add(note("a"))))
        editor.execute(add(note("b")))
        editor.execute(add(note("c")))
        editor.execute(EditAnnotations("Delete", listOf(AnnotationChange(note("a"), null), AnnotationChange(note("b"), null))))
        assertEquals(listOf("c"), editor.ids)
        editor.undo()
        assertEquals(listOf("a", "b", "c"), editor.ids)
        editor.redo()
        assertEquals(listOf("c"), editor.ids)
        repeat(4) { editor.undo() }
        assertFalse(editor.state.value.canUndo)
        assertFalse(editor.state.value.isModified)
        assertSame(file, editor.current())
    }

    @Test
    fun mergesOneDragIntoOneStep() = runTest {
        val editor = editor()
        editor.execute(add(note("a", "0")))
        for (step in 1..5) {
            val before = editor.state.value.annotations["a"]!!
            editor.execute(EditAnnotations("Width", listOf(AnnotationChange(before, before.copy(contents = "$step"))), "width"))
        }
        editor.undo()
        assertEquals("0", editor.state.value.annotations["a"]!!.contents)
        editor.redo()
        assertEquals("5", editor.state.value.annotations["a"]!!.contents)
    }

    @Test
    fun replacingTheFileIsOneStepInTheSameHistory() = runTest {
        val editor = editor()
        editor.execute(add(note("a")))
        val pages = PageMap.identity(3).delete(setOf(0))
        editor.replace("Delete page", pages) {
            assertEquals("file+a", it.text())
            DocumentFile("shorter".encodeToByteArray(), "new password")
        }
        val state = editor.state.value
        assertEquals("shorter", state.file.text())
        assertEquals("new password", state.file.password)
        assertEquals("Delete page", state.undoLabel)
        assertEquals(1, state.shift!!.follow(2))
        assertNull(state.shift!!.follow(0))
        editor.undo()
        assertSame(file, editor.state.value.file)
        assertEquals(listOf("a"), editor.ids)
        assertEquals(2, editor.state.value.shift!!.follow(1))
        editor.redo()
        assertEquals("shorter", editor.state.value.file.text())
    }

    @Test
    fun aFailedChangeLeavesEverythingAsItWas() = runTest {
        val editor = editor()
        editor.execute(add(note("a")))
        assertFailsWith<PdfEditException> { editor.replace("Merge") { throw PdfEditException("no") } }
        assertSame(file, editor.state.value.file)
        assertEquals(listOf("a"), editor.ids)
        assertTrue(editor.state.value.canEdit)
        assertEquals("Add note", editor.state.value.undoLabel)
    }

    @Test
    fun refusesEditsDuringALongChange() = runTest {
        val editor = editor()
        val gate = CompletableDeferred<Unit>()
        val change = launch { editor.replace("Slow") { gate.await(); it } }
        testScheduler.runCurrent()
        assertTrue(editor.state.value.busy)
        assertFalse(editor.execute(add(note("a"))))
        editor.undo()
        gate.complete(Unit)
        change.join()
        assertTrue(editor.execute(add(note("a"))))
    }

    @Test
    fun clearingForgetsEarlierVersions() = runTest {
        val editor = editor()
        editor.execute(add(note("a")))
        editor.replace("Redact", clearsHistory = true) { DocumentFile("clean".encodeToByteArray()) }
        val state = editor.state.value
        assertFalse(state.canUndo)
        assertTrue(state.isModified)
        assertEquals(1, state.clearedHistory)
    }

    @Test
    fun oldVersionsGoWhenTheyTakeTooMuchMemory() = runTest {
        val editor = editor(historyBytes = 10)
        repeat(5) { round -> editor.replace("Change $round") { DocumentFile("$round---".encodeToByteArray()) } }
        repeat(2) { editor.undo() }
        assertEquals("2---", editor.state.value.file.text())
        assertFalse(editor.state.value.canUndo)
    }

    @Test
    fun anEditMadeWhileSavingStaysUnsaved() = runTest {
        val editor = editor()
        editor.execute(add(note("a")))
        val version = editor.state.value
        editor.execute(add(note("b")))
        editor.markSaved(version)
        assertTrue(editor.state.value.isModified)
        editor.markSaved()
        assertFalse(editor.state.value.isModified)
        editor.undo()
        assertTrue(editor.state.value.isModified)
    }

    private class Desk(scope: TestScope) {
        val folder = createTempDirectory("drafts").toFile()
        val storage = FileDraftStorage(folder)
        val drafts = Drafts(storage)
        val scope = scope.backgroundScope
        val failures = ArrayList<Exception>()
        /** What the files say; one may be deleted between being listed and being read. */
        fun texts() = files.mapNotNull { runCatching { it.readText() }.getOrNull() }

        val files get() = folder.listFiles()!!.filter { it.extension != "tmp" }

        fun keep(file: DocumentFile, editor: DocumentEditor) = scope.launch { drafts.keep("here.pdf", drafts.origin(file.bytes, file), editor, failures::add) }

        /** File access runs on real threads that the test clock does not wait for. */
        fun waitFor(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 5_000_000_000
            while (!condition()) {
                check(System.nanoTime() < end) { "Timed out: $what, ${folder.list()?.toList()}" }
                Thread.sleep(5)
                tick()
            }
        }

        val tick: () -> Unit = { scope.testScheduler.advanceUntilIdle(); scope.testScheduler.advanceTimeBy(1_000) }
    }

    @Test
    fun draftsBringBackAnnotations() = runTest {
        val desk = Desk(this)
        val editor = editor()
        desk.keep(file, editor)
        editor.execute(add(note("a", "kept")))
        desk.waitFor("the draft") { desk.files.size == 1 }
        val draft = assertNotNull(Drafts(desk.storage).find("here.pdf", file.bytes))
        assertNull(draft.bytes)
        assertFalse(draft.originChanged)
        assertEquals(listOf("kept"), draft.changes.added.map { it.contents })
        assertTrue(Drafts(desk.storage).find("here.pdf", "other".encodeToByteArray())!!.originChanged)
        assertNull(Drafts(desk.storage).find("there.pdf", file.bytes))
        assertEquals(listOf("here.pdf"), Drafts(desk.storage).locations())
        editor.markSaved()
        desk.waitFor("the draft to go") { desk.files.isEmpty() }
        assertEquals(emptyList(), desk.failures)
    }

    @Test
    fun aRestoredDraftIsOneStepThatCanBeUndone() = runTest {
        val old = note("a", "old")
        val stored = AnnotationSet(listOf(old, note("b", "second")))
        val changes = AnnotationChanges(
            added = listOf(note("c", "new"), note("d", "past the end").copy(page = 9)),
            updated = listOf(old.copy(contents = "edited")),
            removed = listOf("b"),
        )
        val editor = DocumentEditor(file, FakeAnnotator(stored)).also { it.load() }
        assertTrue(editor.restore(RestoredDraft(null, changes, originChanged = false), pageCount = 5))
        assertEquals(listOf("edited", "new"), editor.state.value.annotations.items.map { it.contents })
        assertTrue(editor.state.value.isModified)
        editor.undo()
        assertEquals(stored, editor.state.value.annotations)
        assertFalse(editor.state.value.isModified)
        // The file on disk is another one now, so only what was added can be trusted.
        assertTrue(editor.restore(RestoredDraft(null, changes, originChanged = true), pageCount = 5))
        assertEquals(listOf("old", "second", "new"), editor.state.value.annotations.items.map { it.contents })
    }

    @Test
    fun draftsKeepAChangedFileAndDropItWhenHistoryIsCleared() = runTest {
        val desk = Desk(this)
        val editor = editor()
        desk.keep(file, editor)
        editor.replace("Rotate") { DocumentFile("private text".encodeToByteArray()) }
        desk.waitFor("the draft") { desk.files.size == 2 }
        assertEquals("private text", desk.drafts.find("here.pdf", file.bytes)!!.bytes!!.decodeToString())
        editor.replace("Redact", clearsHistory = true) { DocumentFile("clean".encodeToByteArray()) }
        desk.waitFor("the new draft") { desk.texts().singleOrNull { "{" !in it } == "clean" }
        assertTrue(desk.texts().none { "private" in it })
    }

    @Test
    fun aProtectedDocumentLeavesNoReadableDraft() = runTest {
        val desk = Desk(this)
        val locked = DocumentFile("locked".encodeToByteArray(), "secret")
        val editor = DocumentEditor(locked, annotator).also { it.load() }
        editor.execute(add(note("a", "private remark")))
        desk.drafts.save("here.pdf", desk.drafts.origin(locked.bytes, locked), editor)
        assertTrue(desk.files.none { "private remark" in it.readText() || "secret" in it.readText() })
        assertEquals("locked+a", desk.drafts.find("here.pdf", locked.bytes)!!.bytes!!.decodeToString())
    }
}
