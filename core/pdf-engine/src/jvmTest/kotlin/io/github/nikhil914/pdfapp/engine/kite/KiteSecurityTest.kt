@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.DatePattern
import io.github.nikhil914.pdfapp.domain.DocumentPermissions
import io.github.nikhil914.pdfapp.domain.DocumentProperties
import io.github.nikhil914.pdfapp.domain.FieldFormat
import io.github.nikhil914.pdfapp.domain.FieldKind
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SignatureReport.Changes
import io.github.nikhil914.pdfapp.domain.SignatureReport.State
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason
import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.SigningRequest
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.filters.FilterChain
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KiteSecurityTest {
    private val security = KiteSecurity()
    private val form = DocumentFile(applicationForm())

    private suspend fun <T> shown(bytes: ByteArray, password: String? = null, block: suspend (PdfDocumentHandle) -> T): T {
        val document = PdfiumEngine().open(bytes, password)
        return try {
            block(document)
        } finally {
            document.close()
        }
    }

    private suspend fun render(bytes: ByteArray, page: Int, name: String): RasterImage = shown(bytes) { document ->
        val size = document.pageSizes[page]
        document.render(page, size.width.toInt() * 2, size.height.toInt() * 2).also { it.save(name) }
    }

    private fun RasterImage.save(name: String) {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) for (x in 0 until width) {
            val at = (y * width + x) * 4
            image.setRGB(x, y, (rgba[at].toInt() and 255 shl 16) or (rgba[at + 1].toInt() and 255 shl 8) or (rgba[at + 2].toInt() and 255))
        }
        ImageIO.write(image, "png", File("build/security-renders").apply { mkdirs() }.resolve("$name.png"))
    }

    /** Dark pixels in a rectangle given in page points from the top left of the shown page. */
    private fun RasterImage.ink(left: Int, top: Int, right: Int, bottom: Int): Int =
        (top * 2 until bottom * 2).sumOf { y -> (left * 2 until right * 2).count { x -> (rgba[(y * width + x) * 4 + 1].toInt() and 255) < 128 } }

    /** Every byte of the file as text, with all streams unpacked. */
    private fun everything(bytes: ByteArray): String {
        val document = PdfDocument.open(bytes)
        val unpacked = document.xref.keys.mapNotNull { document.resolve(PdfReference(it, 0)) }.joinToString("\n") { value ->
            if (value is PdfStream) "${value.dict}" + runCatching { FilterChain.decode(value).toString(Charsets.ISO_8859_1) }.getOrDefault("") else "$value"
        }
        return bytes.toString(Charsets.ISO_8859_1) + unpacked
    }

    private fun failure(block: suspend () -> Unit) = assertFailsWith<PdfSecurityException> { runBlocking { block() } }.reason

    @Test
    fun readsEveryKindOfField() = runBlocking {
        val fields = security.form(form).fields.associateBy { it.name }
        assertEquals(
            listOf(
                "name" to FieldKind.Text, "notes" to FieldKind.Text, "born" to FieldKind.Text, "amount" to FieldKind.Text,
                "fixed" to FieldKind.Text, "agree" to FieldKind.Checkbox, "country" to FieldKind.Dropdown,
                "days" to FieldKind.ListBox, "size" to FieldKind.Radio,
            ),
            fields.values.map { it.name to it.kind },
        )
        val name = fields.getValue("name")
        assertEquals("Full name", name.label)
        assertTrue(name.required)
        assertEquals(listOf("Nobody"), name.defaults)
        assertEquals(PdfRect(50f, 500f, 250f, 520f), name.widgets.single().rect)
        assertTrue(fields.getValue("notes").multiline)
        assertEquals(40, fields.getValue("notes").maxLength)
        assertEquals(FieldFormat.Date(DatePattern.of("dd/mm/yyyy")!!), fields.getValue("born").format)
        assertEquals(FieldFormat.Number(2), fields.getValue("amount").format)
        assertFalse(fields.getValue("fixed").fillable)
        assertEquals(listOf("India", "Norway"), fields.getValue("country").options.map { it.label })
        assertEquals(listOf("Small", "Large"), fields.getValue("size").widgets.map { it.option })
    }

    @Test
    fun fillsResetsAndFlattens() = runBlocking {
        val values = mapOf(
            "name" to listOf("Asha Rao"),
            "notes" to listOf("First line\nsecond <&> line"),
            "born" to listOf("29/02/2024"),
            "amount" to listOf("1250.50"),
            "agree" to listOf("On"),
            "country" to listOf("NO"),
            "days" to listOf("Mon", "Wed"),
            "size" to listOf("Large"),
        )
        val filled = security.fill(form, values)
        assertEquals(emptyList(), filled.unsupported)
        val stored = security.form(DocumentFile(filled.bytes)).fields.associate { it.name to it.values }
        for ((name, value) in values) assertEquals(value, stored[name], name)

        val before = render(form.bytes, 0, "form-empty")
        val after = render(filled.bytes, 0, "form-filled")
        val spots = mapOf(
            "name" to listOf(52, 323, 250, 341), "agree" to listOf(51, 509, 63, 521),
            "country" to listOf(52, 533, 250, 551), "days" to listOf(52, 563, 250, 621), "size" to listOf(82, 640, 92, 650),
        )
        for ((name, box) in spots) {
            val (left, top, right, bottom) = box
            assertTrue(after.ink(left, top, right, bottom) != before.ink(left, top, right, bottom), "$name looks the same")
        }

        val reset = security.form(DocumentFile(security.reset(DocumentFile(filled.bytes)))).fields.associate { it.name to it.values }
        assertEquals(listOf("Nobody"), reset["name"])
        assertEquals(listOf("Read only"), reset["fixed"])
        for (name in values.keys - "name") assertEquals(emptyList(), reset[name], name)

        val flat = security.flatten(DocumentFile(filled.bytes))
        assertEquals(emptyList(), security.form(DocumentFile(flat)).fields)
        val drawn = render(flat, 0, "form-flat")
        for ((name, box) in spots) {
            val (left, top, right, bottom) = box
            assertEquals(after.ink(left, top, right, bottom).toDouble(), drawn.ink(left, top, right, bottom).toDouble(), 40.0, name)
        }
        val text = shown(flat) { it.text(0).text }
        assertTrue("Asha Rao" in text && "Read only" in text, text)
        assertFalse("AcroForm" in everything(flat))
    }

    @Test
    fun refusesValuesTheFieldCannotHold() {
        fun refuse(name: String, vararg values: String) {
            assertFailsWith<IllegalArgumentException>(name) { runBlocking { security.fill(form, mapOf(name to values.toList())) } }
        }
        refuse("born", "31/02/2024")
        refuse("amount", "twelve")
        refuse("notes", "x".repeat(41))
        refuse("country", "SE")
        refuse("size", "Medium")
        refuse("fixed", "changed")
        refuse("missing", "value")
    }

    @Test
    fun reportsLettersTheFormFontLacks() = runBlocking {
        val filled = security.fill(form, mapOf("name" to listOf("आशा")))
        assertEquals(listOf("Full name"), filled.unsupported)
        assertEquals(listOf("आशा"), security.form(DocumentFile(filled.bytes)).fields.first { it.name == "name" }.values)
        assertEquals(true, PdfDocument.open(filled.bytes).acroForm?.needAppearances)
    }

    @Test
    fun dropsAnXfaCopyOfTheForm() = runBlocking {
        val hybrid = DocumentFile(applicationForm(xfa = true))
        assertTrue(security.form(hybrid).xfa)
        val filled = security.fill(hybrid, mapOf("name" to listOf("Asha")))
        assertFalse(security.form(DocumentFile(filled.bytes)).xfa)
        assertFalse("<xfa>" in everything(security.flatten(hybrid)))
    }

    @Test
    fun redactionRemovesWhatItCovers() = runBlocking {
        val name = shown(form.bytes) { document ->
            val text = document.text(0)
            val at = text.text.indexOf("Jane Doe")
            (at until at + 8).mapNotNull { text.box(it) }.reduce { a, b -> a.union(b) }
        }
        val areas = listOf(
            RedactionArea(0, name),
            RedactionArea(0, PdfRect(290f, 590f, 410f, 660f)),
            RedactionArea(0, PdfRect(300f, 495f, 340f, 525f)),
            RedactionArea(0, PdfRect(45f, 495f, 255f, 525f)),
        )
        val redacted = security.redact(form, areas)
        shown(redacted.bytes) { document ->
            val text = document.text(0).text
            assertFalse("Jane" in text || "Doe" in text, text)
            assertTrue("Account 12345678 belongs to" in text, text)
            assertTrue("since May" in text, text)
            assertTrue("Nothing private in this line" in text)
        }
        val content = everything(redacted.bytes)
        assertFalse("400 650 l" in content, "the drawing is still in the file")
        assertFalse("40 80 C0 E0" in content, "the picture is still in the file")
        assertFalse("Nobody" in content, "the field value is still in the file")
        assertTrue(render(redacted.bytes, 0, "redacted").ink(302, 320, 338, 344) > 3000)
        assertEquals(
            setOf(
                RedactionLeftover.Page(1, "Jane Doe"),
                RedactionLeftover.Bookmark("File of Jane Doe"),
                RedactionLeftover.Property("Author", "Jane Doe"),
            ),
            redacted.leftovers.toSet(),
        )
    }

    @Test
    fun lineRedactionSparesTheLinesAround() = runBlocking {
        val page = SamplePdf().run {
            val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
            val nested = stream(
                "/Type /XObject /Subtype /Form /BBox [0 0 400 40] /Resources << /Font << /F1 $font 0 R >> >>",
                "BT /F1 12 Tf 0 14 Td [(form se) -20 (cret here)] TJ ET",
            )
            val content = stream(
                "",
                "BT /F1 12 Tf 13 TL 50 700 Td (gypsy above) Tj (keeps secret here) ' 1 0 (gypsy below) \" ET q 1 0 0 1 50 500 cm /Fm1 Do Q",
            )
            val tree = reserve()
            val only = add(
                "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 595 842] /Contents $content 0 R " +
                    "/Resources << /Font << /F1 $font 0 R >> /XObject << /Fm1 $nested 0 R >> >> >>",
            )
            set(tree, "<< /Type /Pages /Kids [$only 0 R] /Count 1 >>")
            bytes(add("<< /Type /Catalog /Pages $tree 0 R >>"), add("<< >>"))
        }
        val areas = shown(page) { document ->
            val text = document.text(0)
            Regex("secret").findAll(text.text).map { hit -> hit.range.mapNotNull(text::box).reduce { a, b -> a.union(b) } }.toList()
        }.map { RedactionArea(0, it, line = true) }
        assertEquals(2, areas.size)
        val redacted = security.redact(DocumentFile(page), areas)
        val text = shown(redacted.bytes) { it.text(0).text }
        for (kept in listOf("gypsy above", "keeps", "here", "gypsy below", "form")) assertTrue(kept in text, "$kept: $text")
        assertFalse("secret" in text, text)
        val before = render(page, 0, "lines-before")
        val after = render(redacted.bytes, 0, "lines-after")
        assertEquals(before.ink(50, 130, 200, 142), after.ink(50, 130, 200, 142))
    }

    @Test
    fun redactsOnTurnedPages() = runBlocking {
        val redacted = security.redact(form, listOf(RedactionArea(1, PdfRect(185f, 90f, 205f, 400f))))
        assertEquals("", shown(redacted.bytes) { it.text(1).text }.trim())
        assertTrue(shown(redacted.bytes) { "Jane Doe" in it.text(0).text })
    }

    @Test
    fun protectsWithPasswordsAndPermissions() = runBlocking {
        val settings = ProtectionSettings("open", "owner", DocumentPermissions(changeContent = false, copyText = false, fillForms = false, annotate = false))
        val locked = security.protect(form, settings)
        assertFalse("Jane Doe" in locked.toString(Charsets.ISO_8859_1))
        assertTrue("/AESV3" in locked.toString(Charsets.ISO_8859_1))
        val refused = assertFailsWith<PdfOpenException> { shown(locked) { } }
        assertEquals(PdfOpenException.Reason.PasswordRequired, refused.reason)
        assertTrue("Jane Doe" in shown(locked, "open") { it.text(0).text })

        val reader = DocumentFile(locked, "open")
        assertEquals(settings.permissions, security.inspect(reader).permissions)
        assertEquals(Reason.NotPermitted, failure { security.fill(reader, mapOf("name" to listOf("x"))) })
        assertEquals(Reason.NotPermitted, failure { security.removeProtection(reader) })
        assertEquals(Reason.NotPermitted, failure { security.redact(reader, listOf(RedactionArea(0, PdfRect(0f, 0f, 9f, 9f)))) })

        val owner = DocumentFile(locked, "owner")
        assertTrue(security.inspect(owner).permissions.unrestricted)
        val filled = security.fill(owner, mapOf("name" to listOf("Asha")))
        assertTrue(security.inspect(DocumentFile(filled.bytes, "open")).encrypted)
        val opened = security.removeProtection(DocumentFile(filled.bytes, "owner"))
        assertFalse(security.inspect(DocumentFile(opened)).encrypted)
        assertEquals(listOf("Asha"), security.form(DocumentFile(opened)).fields.first().values)
    }

    @Test
    fun editsAndRemovesHiddenData() = runBlocking {
        val before = security.inspect(form)
        assertEquals(DocumentProperties(title = "Application", author = "Jane Doe"), before.properties)
        assertEquals("Loans", before.otherProperties["Department"])
        assertEquals(listOf("notes.txt"), before.attachments)
        assertTrue(before.hasScripts)

        val renamed = security.setProperties(form, before.properties.copy(title = "Søknad", author = ""))
        assertEquals("Søknad", security.inspect(DocumentFile(renamed)).properties.title)
        assertFalse("(Jane Doe)" in renamed.toString(Charsets.ISO_8859_1))

        val clean = security.removeHiddenData(form)
        val after = security.inspect(DocumentFile(clean))
        assertEquals(DocumentProperties(), after.properties)
        assertEquals(emptyMap(), after.otherProperties)
        assertEquals(emptyList(), after.attachments)
        assertFalse(after.hasScripts)
        val content = everything(clean)
        for (trace in listOf("hidden-metadata", "attached-secret", "app.alert", "Loans", "notes.txt")) assertFalse(trace in content, trace)
        assertTrue("Jane Doe" in shown(clean) { it.text(0).text })
        assertEquals(9, security.form(DocumentFile(clean)).fields.size)
    }

    private val ink = SignatureArt.Ink(
        strokes = listOf(
            listOf(InkPoint(10f, 80f, 0.2f), InkPoint(40f, 10f, 0.9f), InkPoint(70f, 80f, 0.4f), InkPoint(120f, 40f), InkPoint(190f, 60f)),
            listOf(InkPoint(195f, 90f)),
        ),
        width = 200f, height = 100f, penWidth = 4f, color = 0x102080,
    )

    /** An L in the top left on nothing. */
    private fun picture(opaque: Boolean): SignatureArt.Picture {
        val size = 40
        val rgba = ByteArray(size * size * 4) { if (opaque) 255.toByte() else 0 }
        for (y in 0 until size) for (x in 0 until size) {
            if (x > 8 && y < 32) continue
            val at = (y * size + x) * 4
            rgba[at] = 0
            rgba[at + 1] = 0
            rgba[at + 2] = if (opaque && x > 20) 200.toByte() else 0
            rgba[at + 3] = 255.toByte()
        }
        return SignatureArt.Picture(size, size, rgba)
    }

    @Test
    fun drawsSignaturesUprightOnTurnedPages() = runBlocking {
        for (opaque in listOf(true, false)) {
            val art = picture(opaque)
            val plain = security.placeSignature(form, SignaturePlacement(0, PdfRect(300f, 100f, 400f, 200f)), art)
            // Shown at 100..200 from the left and 300..400 from the top once the page is turned.
            val turned = security.placeSignature(form, SignaturePlacement(1, PdfRect(300f, 100f, 400f, 200f)), art)
            val first = render(plain, 0, "picture-plain-$opaque")
            val second = render(turned, 1, "picture-turned-$opaque")
            for ((image, left, top) in listOf(Triple(first, 300, 642), Triple(second, 100, 300))) {
                assertTrue(image.ink(left + 2, top + 5, left + 18, top + 70) > 3500, "the upright of the L is missing")
                assertTrue(image.ink(left + 5, top + 84, left + 95, top + 98) > 4000, "the foot of the L is missing")
                assertTrue(image.ink(left + 30, top + 5, left + 95, top + 70) < 100, "the L is turned")
            }
        }
        val drawn = render(security.placeSignature(form, SignaturePlacement(1, PdfRect(300f, 100f, 350f, 200f)), ink), 1, "ink-turned")
        assertTrue(drawn.ink(100, 300, 200, 350) > 200)
        assertTrue(drawn.ink(194, 340, 200, 350) > 10, "the dot is missing")
        assertTrue("Jane Doe" in shown(security.placeSignature(form, SignaturePlacement(0, PdfRect(300f, 100f, 400f, 200f)), ink)) { it.text(0).text })
    }

    /** A throwaway key and certificate, made with the keytool that comes with Java. */
    private fun signer(kind: String): ByteArray {
        val file = Files.createTempDirectory("signer").resolve("$kind.p12").toFile()
        val key = if (kind == "ec") listOf("-keyalg", "EC", "-groupname", "secp256r1") else listOf("-keyalg", "RSA", "-keysize", "2048")
        val command = listOf(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "signer") + key +
            listOf("-dname", "CN=Test Signer $kind, O=\"Example, Inc\"", "-validity", "3650", "-storetype", "PKCS12") +
            listOf("-keystore", file.path, "-storepass", "secret")
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        return file.readBytes().also { file.parentFile.deleteRecursively() }
    }

    private suspend fun identity(kind: String) = Pkcs12Reader.read(signer(kind), "secret")

    @Test
    fun signsAndVerifies() = runBlocking {
        for (kind in listOf("rsa", "ec")) {
            val identity = identity(kind)
            assertEquals("Test Signer $kind", identity.name)
            val request = SigningRequest(identity, SignaturePlacement(1, PdfRect(300f, 100f, 360f, 320f)), ink, "Approval", "Oslo")
            val signed = security.sign(form, request)
            assertContentEquals(form.bytes, signed.copyOf(form.bytes.size))
            File("build/security-renders").apply { mkdirs() }.resolve("signed-$kind.pdf").writeBytes(signed)
            assertTrue(render(signed, 1, "signed-$kind").ink(100, 300, 320, 360) > 300)

            val report = security.verify(DocumentFile(signed)).single()
            assertEquals(State.Intact, report.state)
            assertEquals("Test Signer $kind", report.signer)
            assertEquals("Approval" to "Oslo", report.reason to report.location)
            assertEquals(Changes.None, report.changes)
            assertFalse(report.trusted || report.revoked || report.expired)
            assertEquals(SignatureVerdict.UnknownSigner, SignatureVerdict.of(listOf(report)))
            val trusted = security.verify(DocumentFile(signed), listOf(assertNotNull(report.certificate)))
            assertEquals(SignatureVerdict.Trusted, SignatureVerdict.of(trusted))
        }
    }

    @Test
    fun noticesChangesAfterSigning() = runBlocking {
        val signed = security.sign(form, SigningRequest(identity("rsa")))
        assertNull(SignatureVerdict.of(security.verify(form)))

        val filled = security.fill(DocumentFile(signed), mapOf("name" to listOf("Asha"))).bytes
        assertEquals(State.Intact to Changes.Allowed, security.verify(DocumentFile(filled)).single().let { it.state to it.changes })

        val twice = security.sign(DocumentFile(signed), SigningRequest(identity("ec"), SignaturePlacement(0, PdfRect(300f, 100f, 500f, 160f)), ink))
        assertEquals(listOf("Signature1", "Signature2"), security.verify(DocumentFile(twice)).map { it.fieldName })
        assertEquals(SignatureVerdict.UnknownSigner, SignatureVerdict.of(security.verify(DocumentFile(twice))))

        val drawn = security.placeSignature(DocumentFile(signed), SignaturePlacement(0, PdfRect(300f, 100f, 400f, 200f)), ink)
        assertEquals(SignatureVerdict.Invalid, SignatureVerdict.of(security.verify(DocumentFile(drawn))))

        val at = signed.toString(Charsets.ISO_8859_1).indexOf("Nothing private")
        val tampered = signed.copyOf().also { it[at] = 'M'.code.toByte() }
        assertEquals(State.Broken, security.verify(DocumentFile(tampered)).single().state)
    }

    @Test
    fun explainsWhySigningIsRefused() = runBlocking {
        val wrong = assertFailsWith<IdentityException> { Pkcs12Reader.read(signer("rsa"), "nope") }
        assertEquals(IdentityException.Reason.WrongPasswordOrDamaged, wrong.reason)
        assertFailsWith<IdentityException> { Pkcs12Reader.read("junk".encodeToByteArray(), "secret") }
        val locked = security.protect(form, ProtectionSettings("open", ""))
        assertEquals(Reason.Encrypted, failure { security.sign(DocumentFile(locked, "open"), SigningRequest(identity("rsa"))) })
        val late = KiteSecurity { 10_000_000_000_000 }
        assertEquals(Reason.CertificateExpired, failure { late.sign(form, SigningRequest(identity("rsa"))) })
    }
}
