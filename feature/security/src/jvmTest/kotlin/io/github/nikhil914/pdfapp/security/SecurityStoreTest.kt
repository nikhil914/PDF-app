package io.github.nikhil914.pdfapp.security

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.DatePattern
import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.DocumentPermissions
import io.github.nikhil914.pdfapp.domain.DocumentProperties
import io.github.nikhil914.pdfapp.domain.DocumentSecurity
import io.github.nikhil914.pdfapp.domain.FieldFormat
import io.github.nikhil914.pdfapp.domain.FieldKind
import io.github.nikhil914.pdfapp.domain.FormField
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations
import io.github.nikhil914.pdfapp.engine.FilledForm
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfSecurity
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.RedactedFile
import io.github.nikhil914.pdfapp.engine.SigningRequest
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.told_not_permitted
import io.github.nikhil914.pdfapp.security.resources.told_value_not_stored
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A document is text here: `name=value` lines, one per field, and anything else is page content. */
private class TextSecurity : PdfSecurity {
    var refuse = false
    var signatures = 0
    val steps = ArrayList<String>()
    private val template = listOf(
        FormField("name", "Name", FieldKind.Text, emptyList(), required = true),
        FormField("born", "Born", FieldKind.Text, emptyList(), format = FieldFormat.Date(DatePattern.of("dd/mm/yyyy")!!)),
    )

    private fun lines(file: DocumentFile) = file.bytes.decodeToString().lines()

    private fun step(name: String) {
        steps += name
        if (refuse) throw PdfSecurityException(PdfSecurityException.Reason.NotPermitted)
    }

    override suspend fun inspect(file: DocumentFile) = DocumentSecurity(
        file.password != null, DocumentPermissions(), DocumentProperties(), emptyMap(), emptyList(), false, signatures, false,
    )

    override suspend fun form(file: DocumentFile) = DocumentForm(
        template.map { field ->
            val value = lines(file).firstOrNull { it.startsWith("${field.name}=") }?.substringAfter('=')
            field.copy(values = listOfNotNull(value?.ifEmpty { null }))
        },
    )

    override suspend fun fill(file: DocumentFile, values: Map<String, List<String>>): FilledForm {
        step("fill $values")
        val rest = lines(file).filter { it.substringBefore('=') !in values }
        return FilledForm((rest + values.map { "${it.key}=${it.value.firstOrNull().orEmpty()}" }).joinToString("\n").encodeToByteArray(), emptyList())
    }

    override suspend fun reset(file: DocumentFile): ByteArray = lines(file).filter { '=' !in it }.joinToString("\n").encodeToByteArray()

    override suspend fun flatten(file: DocumentFile): ByteArray = file.bytes.copyOf()

    override suspend fun placeSignature(file: DocumentFile, placement: SignaturePlacement, art: SignatureArt): ByteArray {
        step("place on ${placement.page}")
        return file.bytes + "\nsignature".encodeToByteArray()
    }

    override suspend fun sign(file: DocumentFile, request: SigningRequest): ByteArray = file.bytes

    override suspend fun verify(file: DocumentFile, trusted: List<ByteArray>) = List(signatures) {
        SignatureReport(
            "Signature1", SignatureReport.State.Intact, "Someone", null, trusted.any(CERTIFICATE::contentEquals),
            revoked = false, expired = false, SignatureReport.Changes.None, null, null, null, CERTIFICATE,
        )
    }

    override suspend fun protect(file: DocumentFile, settings: ProtectionSettings): ByteArray = file.bytes.copyOf()

    override suspend fun removeProtection(file: DocumentFile): ByteArray = file.bytes.copyOf()

    override suspend fun setProperties(file: DocumentFile, properties: DocumentProperties): ByteArray = file.bytes.copyOf()

    override suspend fun removeHiddenData(file: DocumentFile): ByteArray = file.bytes.copyOf()

    override suspend fun redact(file: DocumentFile, areas: List<RedactionArea>): RedactedFile {
        step("redact ${areas.size}")
        return RedactedFile("gone".encodeToByteArray(), listOf(RedactionLeftover.Bookmark("secret")))
    }

    companion object {
        val CERTIFICATE = byteArrayOf(1, 2, 3)
    }
}

private class NoAnnotations : PdfAnnotator {
    override suspend fun read(file: DocumentFile) = FileAnnotations()

    override suspend fun write(file: DocumentFile, changes: AnnotationChanges) = file
}

private class MemoryStorage(var text: String? = null) : TextStorage {
    override suspend fun read() = text

    override suspend fun write(text: String) {
        this.text = text
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SecurityStoreTest {
    private val security = TextSecurity()
    private val editor = DocumentEditor(DocumentFile("page".encodeToByteArray()), NoAnnotations())
    private val storage = MemoryStorage()

    private suspend fun TestScope.store(): SecurityStore {
        editor.load()
        val store = SecurityStore(editor, security, { _, _ -> error("not used") }, SignatureBook(storage), backgroundScope)
        runCurrent()
        return store
    }

    private fun text() = editor.state.value.file.bytes.decodeToString()

    private fun SecurityStore.type(name: String, value: String) =
        setField(state.value.form.fields.first { it.name == name }, listOf(value).filter { it.isNotEmpty() })

    @Test
    fun typingIsStoredOnceAfterAPause() = runTest {
        val store = store()
        store.type("name", "A")
        store.type("name", "Ada")
        runCurrent()
        assertEquals("page", text())
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals("page\nname=Ada", text())
        assertEquals(listOf("fill {name=[Ada]}"), security.steps)
        assertTrue(store.state.value.draft.changes.isEmpty())
        editor.undo()
        runCurrent()
        assertEquals(emptyList(), store.state.value.valuesOf(store.state.value.form.fields[0]))
    }

    @Test
    fun aValueThatDoesNotFitStaysOnScreenAndIsReported() = runTest {
        val store = store()
        store.type("name", "Ada")
        store.type("born", "31/02/2000")
        store.flush()
        assertEquals("page\nname=Ada", text())
        assertEquals(setOf("born"), store.state.value.draft.changes.keys)
        assertTrue("Born" in assertNotNull(store.state.value.message))
        assertEquals(Res.string.told_value_not_stored, store.state.value.sentence)
        store.dismissMessage()
        store.type("born", "28/02/2000")
        store.flush()
        assertEquals("page\nname=Ada\nborn=28/02/2000", text())
        assertNull(store.state.value.message)
    }

    @Test
    fun aRefusedChangeKeepsWhatWasTyped() = runTest {
        val store = store()
        security.refuse = true
        store.type("name", "Ada")
        store.flush()
        assertEquals("page", text())
        assertNotNull(store.state.value.message)
        assertEquals(Res.string.told_not_permitted, store.state.value.sentence)
        security.refuse = false
        store.flush()
        assertEquals("page\nname=Ada", text())
    }

    @Test
    fun redactionStoresTypedValuesFirstAndLeavesNoHistory() = runTest {
        val store = store()
        store.type("name", "Ada")
        store.startRedacting()
        store.mark(listOf(RedactionArea(0, PdfRect(0f, 0f, 9f, 9f)), RedactionArea(1, PdfRect(0f, 0f, 9f, 9f))))
        store.redact()
        runCurrent()
        assertEquals(listOf("fill {name=[Ada]}", "redact 2"), security.steps)
        assertEquals("gone", text())
        assertFalse(editor.state.value.canUndo)
        val state = store.state.value
        assertEquals(SecurityDialog.Leftovers to listOf(RedactionLeftover.Bookmark("secret")), state.dialog to state.leftovers)
        assertTrue(state.areas.isEmpty() && !state.redacting && !state.working)
    }

    @Test
    fun passwordsReplaceTheOneTheDocumentOpensWith() = runTest {
        val store = store()
        store.protect(ProtectionSettings("open", "owner"))
        runCurrent()
        assertEquals("owner", editor.state.value.file.password)
        assertFalse(editor.state.value.canUndo)
        assertTrue(store.state.value.details!!.encrypted)
        store.setProperties(DocumentProperties("Title"))
        runCurrent()
        assertEquals("owner", editor.state.value.file.password)
        store.removeProtection()
        runCurrent()
        assertNull(editor.state.value.file.password)
    }

    @Test
    fun aSignatureIsPlacedOnlyOnceItHasASpot() = runTest {
        val store = store()
        val art = SignatureArt.Ink(listOf(listOf(InkPoint(1f, 1f), InkPoint(5f, 5f))), 10f, 10f, 1f, 0)
        store.startPlacing(art)
        store.finishPlacing()
        runCurrent()
        assertEquals("page", text())
        store.place(SignaturePlacement(2, PdfRect(0f, 0f, 9f, 9f)))
        store.finishPlacing()
        runCurrent()
        assertEquals(listOf("place on 2"), security.steps)
        assertNull(store.state.value.placing)
    }

    @Test
    fun trustingASignerChangesTheVerdict() = runTest {
        security.signatures = 1
        val store = store()
        assertEquals(SignatureVerdict.UnknownSigner, store.state.value.verdict)
        store.trust(TextSecurity.CERTIFICATE)
        runCurrent()
        assertEquals(SignatureVerdict.Trusted, store.state.value.verdict)
        store.distrust(TextSecurity.CERTIFICATE)
        runCurrent()
        assertEquals(SignatureVerdict.UnknownSigner, store.state.value.verdict)
    }

    @Test
    fun signaturesAreRemembered() = runTest {
        val book = SignatureBook(storage)
        val ink = SignatureArt.Ink(listOf(listOf(InkPoint(1f, 2f, 0.3f))), 10f, 5f, 2f, 0x123456)
        book.add(ink)
        book.add(SignatureArt.Picture(1, 2, ByteArray(8) { it.toByte() }))
        book.trust(byteArrayOf(9))
        val again = SignatureBook(storage).apply { load() }.data.value
        assertContentEquals(ByteArray(8) { it.toByte() }, (again.signatures[0].art as SignatureArt.Picture).rgba)
        assertEquals(ink, again.signatures[1].art)
        assertContentEquals(byteArrayOf(9), again.trusted.single())
        val broken = SignatureBook(MemoryStorage("{nonsense")).apply { load() }
        assertTrue(broken.data.value.signatures.isEmpty())
    }

    @Test
    fun signaturesStayOnThePage() {
        val spot = signatureSpot(ViewPoint(990f, 5f), aspectRatio = 3f, width = 1000f, height = 1400f)
        assertEquals(ViewRect(700f, 0f, 1000f, 100f), spot)
        assertEquals(ViewRect(0f, 1300f, 300f, 1400f), spot.movedBy(-2000f, 5000f, 1000f, 1400f))
        assertEquals(spot, spot.stretchedTo(5000f, 40f, 1000f, 1400f))
        assertEquals(60f, spot.stretchedTo(-5f, 60f, 1000f, 1400f).width)
    }
}
