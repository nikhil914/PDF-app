package io.github.nikhil914.pdfapp.security

import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.DocumentSecurity
import io.github.nikhil914.pdfapp.domain.FieldProblem
import io.github.nikhil914.pdfapp.domain.FormDraft
import io.github.nikhil914.pdfapp.domain.FormField
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.SigningIdentity
import org.jetbrains.compose.resources.StringResource
import kotlin.math.min

enum class SecurityDialog { Signatures, Certificate, SignatureDetails, Protection, Properties, ResetForm, FlattenForm, Redact, Leftovers }

/** Signing with a certificate, once the user has said how. */
class SigningDetails(val identity: SigningIdentity, val reason: String, val location: String)

/** A signature waiting for its place. With [signing] it is also a digital signature. */
data class Placing(val art: SignatureArt, val signing: SigningDetails? = null, val placement: SignaturePlacement? = null)

/** What was just added to the document, until the user has been told. */
enum class Signed { Picture, Certificate }

data class SecurityState(
    /** Null until the document has been looked at, or when it cannot be read for changing. */
    val details: DocumentSecurity? = null,
    val form: DocumentForm = DocumentForm(emptyList()),
    val draft: FormDraft = FormDraft(),
    val reports: List<SignatureReport> = emptyList(),
    /** The certificate to use once a look has been chosen for the signature. */
    val signing: SigningDetails? = null,
    val placing: Placing? = null,
    val redacting: Boolean = false,
    val areas: List<RedactionArea> = emptyList(),
    val leftovers: List<RedactionLeftover> = emptyList(),
    val dialog: SecurityDialog? = null,
    val working: Boolean = false,
    /** What [message] is put into, in the language of the user. Null when [message] can be shown as it is. */
    val sentence: StringResource? = null,
    /** Not null while there is something to tell the user, even when [sentence] says it all. */
    val message: String? = null,
    val signed: Signed? = null,
) {
    val verdict: SignatureVerdict? get() = SignatureVerdict.of(reports)

    val canFill: Boolean
        get() = details != null && !details.locked && details.permissions.let { it.fillForms || it.annotate }

    val canChange: Boolean get() = details != null && !details.locked && details.permissions.changeContent

    /** Only full access may change or remove the passwords. */
    val canProtect: Boolean get() = details != null && !details.locked && details.permissions.unrestricted

    val canSign: Boolean get() = canChange && details?.encrypted == false

    fun valuesOf(field: FormField): List<String> = draft.valuesOf(field)

    /** What is wrong with a value being typed. An empty required field is not reported while filling. */
    fun problemOf(field: FormField): FieldProblem? =
        draft.changes[field.name]?.let(field::problemWith).takeIf { it != FieldProblem.Missing }
}

/** Where a signature of [aspectRatio] lands on a page of [width] by [height] pixels when dropped at [at]. */
internal fun signatureSpot(at: ViewPoint, aspectRatio: Float, width: Float, height: Float): ViewRect {
    val wide = min(width * 0.3f, height * 0.15f * aspectRatio)
    val spot = ViewRect(at.x - wide / 2, at.y - wide / aspectRatio / 2, at.x + wide / 2, at.y + wide / aspectRatio / 2)
    return spot.movedBy(0f, 0f, width, height)
}

/** Moves without leaving the page. */
internal fun ViewRect.movedBy(dx: Float, dy: Float, pageWidth: Float, pageHeight: Float): ViewRect {
    val x = (left + dx).coerceIn(0f, (pageWidth - width).coerceAtLeast(0f))
    val y = (top + dy).coerceIn(0f, (pageHeight - height).coerceAtLeast(0f))
    return ViewRect(x, y, x + width, y + height)
}

/** Drags the bottom right corner to [x], keeping the shape and staying on the page. */
internal fun ViewRect.stretchedTo(x: Float, smallest: Float, pageWidth: Float, pageHeight: Float): ViewRect {
    val ratio = width / height
    val largest = min(pageWidth - left, (pageHeight - top) * ratio)
    val wide = (x - left).coerceIn(min(smallest, largest), largest)
    return ViewRect(left, top, left + wide, top + wide / ratio)
}
