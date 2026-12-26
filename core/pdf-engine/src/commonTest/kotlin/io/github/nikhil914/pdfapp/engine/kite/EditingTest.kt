package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.PlannedPage
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.engine.Compression
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What every platform has to manage, the browser and iOS included. */
class EditingTest {
    private val form = DocumentFile(applicationForm())
    private val annotator = KiteAnnotator()
    private val editor = KitePageEditor()
    private val security = KiteSecurity()

    private suspend fun texts(file: DocumentFile): List<String> {
        val document = KiteEngine().open(file.bytes, file.password)
        return List(document.pageCount) { document.text(it).text }.also { document.close() }
    }

    @Test
    fun annotationsComeBackAsWritten() = runTest {
        val style = AnnotationStyle(PdfColor(0x3366FF), width = 2f)
        val added = listOf(
            PdfAnnotation("ink", 0, AnnotationShape.Ink(listOf(listOf(InkPoint(50f, 60f, 0.4f), InkPoint(90f, 80f, 1f)))), style, "", "Asha", 1_798_312_835_000, 1_798_312_835_000),
            PdfAnnotation("text", 1, AnnotationShape.TextBox(PdfRect(50f, 50f, 200f, 90f)), style, "Café €5", "Asha", 1_798_312_835_000, 1_798_312_835_000),
        )
        val written = annotator.write(form, AnnotationChanges(added = added))
        assertContentEquals(form.bytes, written.bytes.copyOf(form.bytes.size), "the original has to stay as it was")
        assertEquals(added, annotator.read(written).annotations.items.filter { it.id in setOf("ink", "text") })
        val removed = annotator.write(written, AnnotationChanges(removed = listOf("ink")))
        assertEquals(listOf("text"), annotator.read(removed).annotations.items.map { it.id }.filter { it in setOf("ink", "text") })
    }

    @Test
    fun pagesChangePlaces() = runTest {
        val sizes = editor.inspect(form).pageSizes
        val pages = listOf(1, 0, 1).mapIndexed { id, page -> PlannedPage(id.toLong(), PageOrigin.FromFile(SourceId.Open, page), sizes[page]) }
        val arranged = editor.arrange(form, PagePlan(pages, 3))
        val shown = texts(DocumentFile(arranged))
        assertEquals(listOf(true, false, true), shown.map { "Signed for" in it })
        assertTrue("Account 12345678" in shown[1])
        assertEquals(shown, texts(DocumentFile(editor.compress(DocumentFile(arranged), Compression.Medium))))
    }

    @Test
    fun formsAreFilledAndFlattened() = runTest {
        val filled = DocumentFile(security.fill(form, mapOf("name" to listOf("Asha Rao"), "country" to listOf("NO"))).bytes)
        assertEquals(listOf("Asha Rao"), security.form(filled).fields.first { it.name == "name" }.values)
        val flat = DocumentFile(security.flatten(filled))
        assertTrue(security.form(flat).fields.isEmpty())
        assertTrue("Asha Rao" in texts(flat).first())
    }

    @Test
    fun redactedWordsAreGone() = runTest {
        val document = KiteEngine().open(form.bytes)
        val text = document.text(0)
        val at = text.text.indexOf("Jane Doe")
        val area = (at until at + 8).mapNotNull { text.box(it) }.reduce { a, b -> a.union(b) }
        document.close()
        val shown = texts(DocumentFile(security.redact(form, listOf(RedactionArea(0, area))).bytes)).first()
        assertFalse("Jane" in shown || "Doe" in shown, shown)
        assertTrue("since May" in shown, shown)
    }

    @Test
    fun passwordsLockAndUnlock() = runTest {
        val locked = security.protect(form, ProtectionSettings("open", "owner"))
        assertFalse("Jane Doe" in locked.toLatin1())
        val refused = assertFailsWith<PdfOpenException> { KiteEngine().open(locked) }
        assertEquals(PdfOpenException.Reason.PasswordRequired, refused.reason)
        assertTrue("Jane Doe" in texts(DocumentFile(locked, "open")).first())
        val opened = security.removeProtection(DocumentFile(locked, "owner"))
        assertFalse(security.inspect(DocumentFile(opened)).encrypted)
    }

    @Test
    fun signaturesAreDrawnIntoThePage() = runTest {
        val art = SignatureArt.Ink(listOf(listOf(InkPoint(0f, 0f), InkPoint(50f, 20f), InkPoint(100f, 0f))), 100f, 20f, 2f, 0x1A3E9C)
        val signed = security.placeSignature(form, SignaturePlacement(0, PdfRect(300f, 100f, 400f, 120f)), art)
        assertTrue(signed.size > form.bytes.size)
        assertEquals(texts(form), texts(DocumentFile(signed)))
    }

    @Test
    fun brokenFilesAreRefused() = runTest {
        val garbage = DocumentFile(ByteArray(300) { (it * 31).toByte() })
        assertFailsWith<PageEditException> { editor.inspect(garbage) }
        assertFailsWith<PdfEditException> { annotator.read(garbage) }
        assertFailsWith<PdfOpenException> { security.inspect(garbage) }
    }

    /** Array errors are no exceptions in a browser unless the compiler is told so. */
    @Test
    fun damagedFilesNeverStopTheApp() = runTest {
        for (cut in listOf(0.3, 0.6, 0.9)) {
            val part = DocumentFile(form.bytes.copyOf((form.bytes.size * cut).toInt()))
            runCatching { annotator.read(part) }.exceptionOrNull()?.let { assertTrue(it is PdfEditException, "$it") }
            runCatching { editor.inspect(part) }.exceptionOrNull()?.let { assertTrue(it is PageEditException, "$it") }
        }
    }
}
