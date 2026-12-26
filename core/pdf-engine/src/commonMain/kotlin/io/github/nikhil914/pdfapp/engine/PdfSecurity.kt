package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.DocumentProperties
import io.github.nikhil914.pdfapp.domain.DocumentSecurity
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.SignatureReport

/**
 * Forms, signatures, passwords and redaction. Every change takes a document and returns the changed
 * one; the input is never modified. A result opens with the password of the input unless noted.
 *
 * Calls throw [PdfOpenException] when the document cannot be read and [PdfSecurityException] when
 * it does not allow the change.
 */
interface PdfSecurity {
    suspend fun inspect(file: DocumentFile): DocumentSecurity

    suspend fun form(file: DocumentFile): DocumentForm

    /** Stores [values] by field name. Earlier signatures stay intact unless the signer forbade filling. */
    suspend fun fill(file: DocumentFile, values: Map<String, List<String>>): FilledForm

    /** Puts every field that is not read-only back to its default value. */
    suspend fun reset(file: DocumentFile): ByteArray

    /** Draws every field into its page, so the values can no longer be changed. */
    suspend fun flatten(file: DocumentFile): ByteArray

    /** Draws [art] on the page. This is a picture and proves nothing about who placed it. */
    suspend fun placeSignature(file: DocumentFile, placement: SignaturePlacement, art: SignatureArt): ByteArray

    /** Signs with a certificate. The result must be saved byte for byte. */
    suspend fun sign(file: DocumentFile, request: SigningRequest): ByteArray

    /** Checks every signature. [trusted] holds the certificates the user trusts, in DER. */
    suspend fun verify(file: DocumentFile, trusted: List<ByteArray> = emptyList()): List<SignatureReport>

    /** Encrypts with AES-256. The result opens with either password of [settings]. */
    suspend fun protect(file: DocumentFile, settings: ProtectionSettings): ByteArray

    /** The result opens without a password. */
    suspend fun removeProtection(file: DocumentFile): ByteArray

    suspend fun setProperties(file: DocumentFile, properties: DocumentProperties): ByteArray

    /** Removes the document information, hidden metadata, attachments and scripts. */
    suspend fun removeHiddenData(file: DocumentFile): ByteArray

    /**
     * Removes the text, drawings and picture pixels inside [areas] from the file and paints the areas
     * black. Fails with [PdfSecurityException.Reason.RedactionIncomplete] rather than return a file
     * in which the areas still hold text.
     */
    suspend fun redact(file: DocumentFile, areas: List<RedactionArea>): RedactedFile
}

/** [unsupported] names the fields whose text has letters the form's font lacks, shown as question marks elsewhere. */
class FilledForm(val bytes: ByteArray, val unsupported: List<String>)

class RedactedFile(val bytes: ByteArray, val leftovers: List<RedactionLeftover>)

class SigningRequest(
    val identity: SigningIdentity,
    /** Null signs without anything to see on the page. */
    val placement: SignaturePlacement? = null,
    val art: SignatureArt? = null,
    val reason: String = "",
    val location: String = "",
)

/** A private key and its certificate, wherever they are kept. */
interface SigningIdentity {
    val name: String
    val issuer: String

    /** Milliseconds since 1970. */
    val validFrom: Long
    val validUntil: Long

    /** The signer's certificate in DER. */
    val certificate: ByteArray

    /** A detached CMS signature in DER over content whose SHA-256 is [digest]. */
    suspend fun sign(digest: ByteArray, timeMillis: Long): ByteArray
}

fun interface SigningIdentityReader {
    /** Reads a PKCS#12 file (`.p12` or `.pfx`). Throws [IdentityException]. */
    suspend fun read(bytes: ByteArray, password: String): SigningIdentity
}

class IdentityException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason { WrongPasswordOrDamaged, NoPrivateKey, UnsupportedKey }
}

class PdfSecurityException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason {
        /** The password that opened the document does not allow this. */
        NotPermitted,

        /** The document uses an old kind of encryption that can be read but not written. */
        OldEncryption,

        /** Encrypted documents cannot be signed. */
        Encrypted,

        /** The certificate is not valid today. */
        CertificateExpired,

        /** A field holds letters this app cannot draw into the page. */
        UnsupportedText,

        /** Text was still readable inside a redacted area. */
        RedactionIncomplete,

        /** The document cannot be changed this way. */
        Failed,
    }
}
