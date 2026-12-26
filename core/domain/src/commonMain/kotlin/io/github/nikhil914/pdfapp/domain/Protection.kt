package io.github.nikhil914.pdfapp.domain

/** What a document lets someone who opened it without the owner password do. */
data class DocumentPermissions(
    val print: Boolean = true,
    val printHighQuality: Boolean = true,
    val changeContent: Boolean = true,
    val copyText: Boolean = true,
    val annotate: Boolean = true,
    val fillForms: Boolean = true,
    val accessibility: Boolean = true,
    val organizePages: Boolean = true,
) {
    val unrestricted: Boolean get() = this == DocumentPermissions()
}

data class DocumentProperties(
    val title: String = "",
    val author: String = "",
    val subject: String = "",
    val keywords: String = "",
    val creator: String = "",
    val producer: String = "",
)

/** What the document carries besides its pages. */
data class DocumentSecurity(
    val encrypted: Boolean,
    /** What the password that opened the document allows. */
    val permissions: DocumentPermissions,
    val properties: DocumentProperties,
    /** Other entries of the document information, such as dates and values added by other programs. */
    val otherProperties: Map<String, String>,
    val attachments: List<String>,
    val hasScripts: Boolean,
    val signatures: Int,
    /** The author certified the document and allows no change at all. */
    val locked: Boolean,
)

/** New passwords for a document. A blank [openPassword] lets anyone open it, within [permissions]. */
data class ProtectionSettings(
    val openPassword: String,
    val ownerPassword: String,
    val permissions: DocumentPermissions = DocumentPermissions(),
) {
    val problem: ProtectionProblem?
        get() = when {
            openPassword.isEmpty() && ownerPassword.isEmpty() -> ProtectionProblem.NoPassword
            maxOf(openPassword.encodeToByteArray().size, ownerPassword.encodeToByteArray().size) > MAX_BYTES -> ProtectionProblem.TooLong
            // Whoever opens with the owner password is not limited, so both must differ to limit anyone.
            !permissions.unrestricted && ownerPassword.isEmpty() -> ProtectionProblem.OwnerPasswordNeeded
            !permissions.unrestricted && ownerPassword == openPassword -> ProtectionProblem.SamePasswords
            else -> null
        }

    /** The password that keeps full access to the result. */
    val fullAccessPassword: String get() = ownerPassword.ifEmpty { openPassword }

    override fun toString(): String = "ProtectionSettings(permissions=$permissions)"

    private companion object {
        // AES-256 encryption ignores everything after this.
        const val MAX_BYTES = 127
    }
}

enum class ProtectionProblem { NoPassword, TooLong, OwnerPasswordNeeded, SamePasswords }

/** An area whose content is to be removed for good. [line] marks one that was fitted to a line of text. */
data class RedactionArea(val page: Int, val rect: PdfRect, val line: Boolean = false)

/** Places outside the redacted areas where removed words can still be read. */
sealed interface RedactionLeftover {
    val text: String

    data class Page(val index: Int, override val text: String) : RedactionLeftover

    data class Bookmark(override val text: String) : RedactionLeftover

    data class Property(val name: String, override val text: String) : RedactionLeftover

    data class Field(val name: String, override val text: String) : RedactionLeftover
}
