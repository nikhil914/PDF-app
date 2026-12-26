@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.DocumentPermissions
import io.github.nikhil914.pdfapp.domain.DocumentProperties
import io.github.nikhil914.pdfapp.domain.DocumentSecurity
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.engine.FilledForm
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfSecurity
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason
import io.github.nikhil914.pdfapp.engine.RedactedFile
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.SigningRequest
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.PdfPermissions
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.KiteWrongPasswordException
import io.github.yuroyami.kitepdf.core.PdfFormatException
import io.github.yuroyami.kitepdf.writer.FlattenMode
import io.github.yuroyami.kitepdf.writer.PdfEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/** [now] is the clock used for signing, in milliseconds since 1970. */
class KiteSecurity(private val now: () -> Long = System::currentTimeMillis) : PdfSecurity {
    override suspend fun inspect(file: DocumentFile): DocumentSecurity = working {
        val document = open(file)
        val info = document.info
        DocumentSecurity(
            encrypted = document.isEncrypted,
            permissions = document.permissions.toDomain(),
            properties = DocumentProperties(
                info.title.orEmpty(), info.author.orEmpty(), info.subject.orEmpty(),
                info.keywords.orEmpty(), info.creator.orEmpty(), info.producer.orEmpty(),
            ),
            otherProperties = buildMap {
                info.creationDate?.let { put("Created", it.readable()) }
                info.modDate?.let { put("Changed", it.readable()) }
                putAll(info.custom)
            },
            attachments = document.attachments.map { it.filename.ifEmpty { it.name } },
            hasScripts = hasScripts(document),
            signatures = document.signatures.size,
            locked = document.signatures.any { it.certificationLevel == 1 },
        )
    }

    override suspend fun form(file: DocumentFile): DocumentForm = working { readForm(open(file)) }

    override suspend fun fill(file: DocumentFile, values: Map<String, List<String>>): FilledForm = working {
        val document = open(file)
        document.require { canFillForms || canModifyAnnotations }
        fillForm(document, document.securityEditor(), values)
    }

    override suspend fun reset(file: DocumentFile): ByteArray = working {
        val document = open(file)
        document.require { canFillForms || canModifyAnnotations }
        val changed = readForm(document).fields.filter { it.fillable && it.values != it.defaults }
        fillForm(document, document.securityEditor(), changed.associate { it.name to it.defaults }).bytes
    }

    override suspend fun flatten(file: DocumentFile): ByteArray = working {
        val document = withoutXfa(file)
        document.require { canModifyContents }
        val ready = drawMissingFields(document, document.securityEditor())?.let { open(DocumentFile(it, file.password)) } ?: document
        val flat = ready.securityEditor().apply { flatten(FlattenMode.Display, widgetsOnly = true) }.saveRewritten()
        val rest = open(DocumentFile(flat, file.password))
        rest.securityEditor().apply { removeFields(rest, this) }.saveRewritten()
    }

    override suspend fun placeSignature(file: DocumentFile, placement: SignaturePlacement, art: SignatureArt): ByteArray = working {
        val document = open(file)
        document.require { canModifyContents }
        val page = document.page(placement.page)
        val rect = placement.rect
        val drawing = SignatureDrawing(rect.width.toDouble(), rect.height.toDouble(), page.turn)
        val editor = document.securityEditor()
        editor.stampPage(page) {
            transform(1.0, 0.0, 0.0, 1.0, rect.left.toDouble(), rect.bottom.toDouble())
            raw(drawing.art(art))
        }
        editor.saveIncremental()
    }

    override suspend fun sign(file: DocumentFile, request: SigningRequest): ByteArray = working {
        signDocument(open(file), request, now())
    }

    override suspend fun verify(file: DocumentFile, trusted: List<ByteArray>): List<SignatureReport> = working {
        open(file).signatures.map { report(it, trusted) }
    }

    override suspend fun protect(file: DocumentFile, settings: ProtectionSettings): ByteArray = working {
        settings.problem?.let { throw IllegalArgumentException(it.name) }
        val document = open(file)
        document.requireFullAccess()
        val editor = document.securityEditor()
        editor.encrypt(settings.openPassword, settings.fullAccessPassword, settings.permissions.toKite(), random = random)
        editor.saveRewritten()
    }

    override suspend fun removeProtection(file: DocumentFile): ByteArray = working {
        val document = open(file)
        document.requireFullAccess()
        document.securityEditor().apply { removeEncryption() }.saveRewritten()
    }

    override suspend fun setProperties(file: DocumentFile, properties: DocumentProperties): ByteArray = working {
        val document = open(file)
        document.require { canModifyContents }
        val editor = document.securityEditor()
        with(properties) { editor.setInfo(title, author, subject, keywords, creator, producer) }
        // Appending keeps signatures readable; rewriting also removes the old values.
        if (document.signatures.isEmpty()) editor.saveRewritten() else editor.saveIncremental()
    }

    override suspend fun removeHiddenData(file: DocumentFile): ByteArray = working {
        val document = open(file)
        document.require { canModifyContents }
        document.securityEditor().apply { stripHiddenData(document, this) }.saveRewritten()
    }

    override suspend fun redact(file: DocumentFile, areas: List<RedactionArea>): RedactedFile = working {
        val document = withoutXfa(file)
        document.require { canModifyContents }
        redactDocument(document, areas, reopen = { open(DocumentFile(it, file.password)) }, edit = { it.securityEditor() })
    }

    /** An XFA form repeats every field value in a stream of its own, so it goes before the fields change. */
    private fun withoutXfa(file: DocumentFile): PdfDocument {
        val document = open(file)
        if (document.acroForm?.hasXfa != true) return document
        document.require { canModifyContents }
        val editor = document.securityEditor()
        dropXfa(document, editor)
        return open(DocumentFile(editor.saveRewritten(), file.password))
    }

    private suspend fun <T> working(block: suspend () -> T): T = withContext(Dispatchers.Default) {
        try {
            block()
        } catch (failure: Exception) {
            when (failure) {
                is CancellationException, is PdfOpenException, is PdfSecurityException, is IllegalArgumentException -> throw failure
                else -> throw PdfSecurityException(Reason.Failed, failure)
            }
        }
    }
}

private val random: Random = SecureRandom().asKotlinRandom()

internal fun open(file: DocumentFile): PdfDocument {
    val password = file.password.orEmpty()
    try {
        return PdfDocument.open(file.bytes, password.encodeToByteArray())
    } catch (failure: KiteWrongPasswordException) {
        val reason = if (password.isEmpty()) PdfOpenException.Reason.PasswordRequired else PdfOpenException.Reason.WrongPassword
        throw PdfOpenException(reason, failure)
    } catch (failure: PdfFormatException) {
        throw PdfOpenException(PdfOpenException.Reason.Damaged, failure)
    }
}

private fun PdfDocument.securityEditor(): PdfEditor = try {
    edit(random)
} catch (failure: IllegalArgumentException) {
    throw PdfSecurityException(if (isEncrypted) Reason.OldEncryption else Reason.Failed, failure)
}

private inline fun PdfDocument.require(allowed: PdfPermissions.() -> Boolean) {
    if (!permissions.allowed()) throw PdfSecurityException(Reason.NotPermitted)
}

/** Only the owner may change or lift the protection. */
private fun PdfDocument.requireFullAccess() {
    if (!permissions.toDomain().unrestricted) throw PdfSecurityException(Reason.NotPermitted)
}

internal fun PdfDocument.page(index: Int): PdfPage =
    requireNotNull(pages.getOrNull(index)) { "page $index of ${pages.size}" }

internal val PdfPage.turn: PageRotation get() = PageRotation.ofQuarterTurns(rotationNormalized / 90)

internal fun PdfRect.toKite() = KiteRectangle(left.toDouble(), bottom.toDouble(), right.toDouble(), top.toDouble())

internal fun KiteRectangle.toDomain(): PdfRect =
    normalized().let { PdfRect(it.left.toFloat(), it.bottom.toFloat(), it.right.toFloat(), it.top.toFloat()) }

private fun PdfPermissions.toDomain() = DocumentPermissions(
    print = canPrint,
    printHighQuality = canPrintHighResolution,
    changeContent = canModifyContents,
    copyText = canCopyContents,
    annotate = canModifyAnnotations,
    fillForms = canFillForms,
    accessibility = canExtractForAccessibility,
    organizePages = canAssembleDocument,
)

private fun DocumentPermissions.toKite() = PdfPermissions(
    canPrint = print,
    canModifyContents = changeContent,
    canCopyContents = copyText,
    canModifyAnnotations = annotate,
    canFillForms = fillForms,
    canExtractForAccessibility = accessibility,
    canAssembleDocument = organizePages,
    canPrintHighResolution = printHighQuality,
    rawFlags = 0,
)
