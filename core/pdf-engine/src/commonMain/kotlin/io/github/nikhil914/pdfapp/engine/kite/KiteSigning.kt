@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.CalendarDate
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.domain.SignatureReport.Changes
import io.github.nikhil914.pdfapp.domain.SignatureReport.State
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason
import io.github.nikhil914.pdfapp.engine.SigningRequest
import io.github.yuroyami.kitepdf.PdfDate
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfRevocation
import io.github.yuroyami.kitepdf.PdfSignature
import io.github.yuroyami.kitepdf.PdfSignatureValidation.Status
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.crypto.Sha256
import io.github.yuroyami.kitepdf.writer.ContentStreamBuilder
import io.github.yuroyami.kitepdf.writer.PdfSigner
import io.github.yuroyami.kitepdf.writer.StandardFont

internal suspend fun signDocument(document: PdfDocument, request: SigningRequest, time: Long): ByteArray {
    if (document.isEncrypted) throw PdfSecurityException(Reason.Encrypted)
    if (document.signatures.any { it.certificationLevel == 1 }) throw PdfSecurityException(Reason.NotPermitted)
    val identity = request.identity
    if (time !in identity.validFrom..identity.validUntil) throw PdfSecurityException(Reason.CertificateExpired)
    val placement = request.placement
    val page = placement?.let { document.page(it.page) }
    val date = pdfDate(time)
    val options = PdfSigner.Options(
        name = identity.name,
        reason = request.reason.ifBlank { null },
        location = request.location.ifBlank { null },
        signingTime = date,
        appearance = page?.let { shown -> { width, height -> appearance(SignatureDrawing(width, height, shown.turn), request, date) } },
    )
    val names = document.formFields.mapTo(HashSet()) { it.fullyQualifiedName }
    val name = generateSequence(1) { it + 1 }.map { "Signature$it" }.first { it !in names }
    val signer = PdfSigner(document, document.edit())
    signer.prepareSignature(name, placement?.rect?.toKite(), placement?.page ?: 0, options)
    val target = signer.saveForSigning()
    val digest = Sha256.hash(
        target.bytes.copyOfRange(target.byteRange[0], target.byteRange[0] + target.byteRange[1]) +
            target.bytes.copyOfRange(target.byteRange[2], target.byteRange[2] + target.byteRange[3]),
    )
    return PdfSigner.embedSignature(target.bytes, target.byteRange, identity.sign(digest, time))
}

private fun ContentStreamBuilder.appearance(drawing: SignatureDrawing, request: SigningRequest, date: PdfDate) {
    val art = request.art
    val textLeft = if (art == null) 0.0 else drawing.shownWidth / 2
    if (art != null) raw(drawing.art(art, share = 0.5))
    val lines = listOf(
        "Digitally signed by",
        request.identity.name,
        "Date: ${date.readable()}",
        request.reason.ifBlank { null }?.let { "Reason: $it" },
        request.location.ifBlank { null }?.let { "Location: $it" },
    ).filterNotNull().filter { line -> line.all(Char::isDrawable) }
    val room = drawing.shownWidth - textLeft - 2 * PADDING
    // Helvetica averages about half its size per letter.
    val size = minOf(MAX_TEXT, (drawing.shownHeight - 2 * PADDING) / (lines.size * LEADING), room / (lines.maxOf { it.length } * 0.52)).coerceAtLeast(1.0)
    val block = lines.size * size * LEADING
    save()
    raw(drawing.upright)
    setFillGray(0.0)
    lines.forEachIndexed { index, line ->
        val y = (drawing.shownHeight + block) / 2 - size * (LEADING * index + 1)
        text(StandardFont.Helvetica, size, textLeft + PADDING, y, line)
    }
    restore()
}

private const val DAY = 86_400_000L
private const val PADDING = 3.0
private const val LEADING = 1.25
private const val MAX_TEXT = 10.0

internal fun report(signature: PdfSignature, trusted: List<ByteArray>): SignatureReport {
    val result = signature.validate(trusted)
    val signer = result.signer
    return SignatureReport(
        fieldName = signature.field.fullyQualifiedName,
        state = when (result.status) {
            Status.Valid -> State.Intact
            Status.DigestMismatch, Status.Invalid -> State.Broken
            Status.Unsupported, Status.Malformed -> State.Unknown
        },
        signer = signer?.commonName ?: signature.name,
        issuer = signer?.issuer,
        trusted = result.isTrusted,
        revoked = result.chain.any { it.revocation == PdfRevocation.Revoked },
        expired = result.certificatesValidAtSigning == false,
        changes = when {
            !result.isModifiedAfterSigning -> Changes.None
            result.areChangesPermitted -> Changes.Allowed
            else -> Changes.NotAllowed
        },
        signedAt = (result.timestamp?.takeIf { it.isTrusted }?.time ?: result.signedTime ?: signature.signingTime)?.readable(),
        reason = signature.reason,
        location = signature.location,
        certificate = signer?.encoded,
    )
}

private fun pdfDate(time: Long): PdfDate {
    val date = CalendarDate.ofEpochDay(time.floorDiv(DAY))
    val second = (time.mod(DAY) / 1000).toInt()
    return PdfDate(date.year, date.month, date.day, second / 3600, second / 60 % 60, second % 60, 'Z', 0, 0)
}

internal fun PdfDate.readable(): String {
    fun two(value: Int) = value.toString().padStart(2, '0')
    val offset = if (tzSign == '+' || tzSign == '-') "$tzSign${two(tzHour)}:${two(tzMinute)}" else "UTC"
    return "$year-${two(month)}-${two(day)} ${two(hour)}:${two(minute)} $offset"
}
