package io.github.nikhil914.pdfapp.security

import androidx.compose.runtime.Composable
import io.github.nikhil914.pdfapp.domain.FieldProblem
import io.github.nikhil914.pdfapp.domain.ProtectionProblem
import io.github.nikhil914.pdfapp.domain.SignatureReport
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.field_date
import io.github.nikhil914.pdfapp.security.resources.field_missing
import io.github.nikhil914.pdfapp.security.resources.field_not_number
import io.github.nikhil914.pdfapp.security.resources.field_not_option
import io.github.nikhil914.pdfapp.security.resources.field_one_choice
import io.github.nikhil914.pdfapp.security.resources.field_too_long
import io.github.nikhil914.pdfapp.security.resources.identity_no_key
import io.github.nikhil914.pdfapp.security.resources.identity_unsupported
import io.github.nikhil914.pdfapp.security.resources.identity_wrong
import io.github.nikhil914.pdfapp.security.resources.protection_no_password
import io.github.nikhil914.pdfapp.security.resources.protection_owner_needed
import io.github.nikhil914.pdfapp.security.resources.protection_same
import io.github.nikhil914.pdfapp.security.resources.protection_too_long
import io.github.nikhil914.pdfapp.security.resources.report_allowed_changes
import io.github.nikhil914.pdfapp.security.resources.report_broken
import io.github.nikhil914.pdfapp.security.resources.report_expired
import io.github.nikhil914.pdfapp.security.resources.report_not_allowed
import io.github.nikhil914.pdfapp.security.resources.report_revoked
import io.github.nikhil914.pdfapp.security.resources.report_unchanged
import io.github.nikhil914.pdfapp.security.resources.report_unknown
import io.github.nikhil914.pdfapp.security.resources.signed
import io.github.nikhil914.pdfapp.security.resources.told_certificate_expired
import io.github.nikhil914.pdfapp.security.resources.told_encrypted
import io.github.nikhil914.pdfapp.security.resources.told_failed
import io.github.nikhil914.pdfapp.security.resources.told_not_permitted
import io.github.nikhil914.pdfapp.security.resources.told_old_encryption
import io.github.nikhil914.pdfapp.security.resources.told_redaction_incomplete
import io.github.nikhil914.pdfapp.security.resources.told_unsupported_text
import io.github.nikhil914.pdfapp.security.resources.verdict_invalid
import io.github.nikhil914.pdfapp.security.resources.verdict_trusted
import io.github.nikhil914.pdfapp.security.resources.verdict_uncertain
import io.github.nikhil914.pdfapp.security.resources.verdict_unknown
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

internal val Reason.explanation: StringResource
    get() = when (this) {
        Reason.NotPermitted -> Res.string.told_not_permitted
        Reason.OldEncryption -> Res.string.told_old_encryption
        Reason.Encrypted -> Res.string.told_encrypted
        Reason.CertificateExpired -> Res.string.told_certificate_expired
        Reason.UnsupportedText -> Res.string.told_unsupported_text
        Reason.RedactionIncomplete -> Res.string.told_redaction_incomplete
        Reason.Failed -> Res.string.told_failed
    }

internal val IdentityException.Reason.explanation: String
    @Composable get() = when (this) {
        IdentityException.Reason.WrongPasswordOrDamaged -> stringResource(Res.string.identity_wrong)
        IdentityException.Reason.NoPrivateKey -> stringResource(Res.string.identity_no_key)
        IdentityException.Reason.UnsupportedKey -> stringResource(Res.string.identity_unsupported)
    }

internal val FieldProblem.explanation: String
    @Composable get() = when (this) {
        FieldProblem.Missing -> stringResource(Res.string.field_missing)
        FieldProblem.NotANumber -> stringResource(Res.string.field_not_number)
        FieldProblem.NotAnOption -> stringResource(Res.string.field_not_option)
        FieldProblem.TooManyChoices -> stringResource(Res.string.field_one_choice)
        is FieldProblem.TooLong -> stringResource(Res.string.field_too_long, limit)
        is FieldProblem.NotADate -> stringResource(Res.string.field_date, pattern)
    }

internal val ProtectionProblem.explanation: String
    @Composable get() = when (this) {
        ProtectionProblem.NoPassword -> stringResource(Res.string.protection_no_password)
        ProtectionProblem.TooLong -> stringResource(Res.string.protection_too_long)
        ProtectionProblem.OwnerPasswordNeeded -> stringResource(Res.string.protection_owner_needed)
        ProtectionProblem.SamePasswords -> stringResource(Res.string.protection_same)
    }

@Composable
internal fun SignatureVerdict.headline(count: Int): String {
    val signed = pluralStringResource(Res.plurals.signed, count, count)
    return when (this) {
        SignatureVerdict.Trusted -> stringResource(Res.string.verdict_trusted, signed)
        SignatureVerdict.UnknownSigner -> stringResource(Res.string.verdict_unknown, signed)
        SignatureVerdict.Uncertain -> stringResource(Res.string.verdict_uncertain, signed)
        SignatureVerdict.Invalid -> stringResource(Res.string.verdict_invalid, signed)
    }
}

internal val SignatureReport.explanation: String
    @Composable get() = when {
        state == SignatureReport.State.Broken -> stringResource(Res.string.report_broken)
        revoked -> stringResource(Res.string.report_revoked)
        changes == SignatureReport.Changes.NotAllowed -> stringResource(Res.string.report_not_allowed)
        state == SignatureReport.State.Unknown -> stringResource(Res.string.report_unknown)
        expired -> stringResource(Res.string.report_expired)
        changes == SignatureReport.Changes.Allowed -> stringResource(Res.string.report_allowed_changes)
        else -> stringResource(Res.string.report_unchanged)
    }
