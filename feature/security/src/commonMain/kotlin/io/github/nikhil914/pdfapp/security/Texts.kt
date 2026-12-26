package io.github.nikhil914.pdfapp.security

import io.github.nikhil914.pdfapp.domain.FieldProblem
import io.github.nikhil914.pdfapp.domain.ProtectionProblem
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason

internal val Reason.explanation: String
    get() = when (this) {
        Reason.NotPermitted -> "The author of this document does not allow this change. Opening it with the owner password lifts the limit."
        Reason.OldEncryption -> "This document uses an old kind of protection (RC4) that this app can read but not write."
        Reason.Encrypted -> "Documents with a password cannot be signed with a certificate. Remove the password first."
        Reason.CertificateExpired -> "This certificate is not valid today, so it cannot be used to sign."
        Reason.UnsupportedText -> "A field holds letters this app cannot draw into the page, so nothing was changed."
        Reason.RedactionIncomplete -> "Some text would still have been readable under the marked areas, so nothing was changed."
        Reason.Failed -> "This document cannot be changed this way. Nothing was changed."
    }

internal val IdentityException.Reason.explanation: String
    get() = when (this) {
        IdentityException.Reason.WrongPasswordOrDamaged -> "The password is wrong, or this is not a certificate file."
        IdentityException.Reason.NoPrivateKey -> "This file has no private key, so it cannot sign."
        IdentityException.Reason.UnsupportedKey -> "This kind of key is not supported. RSA and elliptic curve keys are."
    }

internal val FieldProblem.explanation: String
    get() = when (this) {
        FieldProblem.Missing -> "Needs a value"
        FieldProblem.NotANumber -> "Not a number"
        FieldProblem.NotAnOption -> "Not one of the choices"
        FieldProblem.TooManyChoices -> "Only one choice is allowed"
        is FieldProblem.TooLong -> "At most $limit characters"
        is FieldProblem.NotADate -> "Write the date as $pattern"
    }

internal val ProtectionProblem.explanation: String
    get() = when (this) {
        ProtectionProblem.NoPassword -> "Enter at least one password."
        ProtectionProblem.TooLong -> "Passwords can have at most 127 characters, fewer with accents or symbols."
        ProtectionProblem.OwnerPasswordNeeded -> "Limits need an owner password, or anyone could lift them."
        ProtectionProblem.SamePasswords -> "The two passwords must differ, or the limits have no effect."
    }

internal fun SignatureVerdict.headline(count: Int): String {
    val signed = if (count == 1) "Signed" else "$count signatures"
    return when (this) {
        SignatureVerdict.Trusted -> "$signed. Unchanged since signing, by a signer you trust."
        SignatureVerdict.UnknownSigner -> "$signed. Unchanged since signing, but you have not confirmed who signed."
        SignatureVerdict.Uncertain -> "$signed, but this app cannot fully check it."
        SignatureVerdict.Invalid -> "$signed, but not valid. The document may have been changed since."
    }
}

internal val SignatureReport.explanation: String
    get() = when {
        state == SignatureReport.State.Broken -> "Not valid: the signed content was changed."
        revoked -> "Not valid: the certificate was revoked."
        changes == SignatureReport.Changes.NotAllowed -> "Not valid: later changes go beyond what the signer allowed."
        state == SignatureReport.State.Unknown -> "This app cannot check this kind of signature."
        expired -> "The certificate was not valid at the time given for signing."
        changes == SignatureReport.Changes.Allowed -> "The signed content is unchanged. Changes the signer allows were added later."
        else -> "The document is unchanged since this signature."
    }
