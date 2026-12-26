package io.github.nikhil914.pdfapp.domain

import io.github.nikhil914.pdfapp.domain.SignatureReport.Changes
import io.github.nikhil914.pdfapp.domain.SignatureReport.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SecurityTest {
    @Test
    fun limitsNeedASeparateOwnerPassword() {
        val limited = DocumentPermissions(print = false)
        assertEquals(ProtectionProblem.NoPassword, ProtectionSettings("", "").problem)
        assertEquals(ProtectionProblem.OwnerPasswordNeeded, ProtectionSettings("a", "", limited).problem)
        assertEquals(ProtectionProblem.SamePasswords, ProtectionSettings("a", "a", limited).problem)
        assertEquals(ProtectionProblem.TooLong, ProtectionSettings("é".repeat(64), "").problem)
        assertNull(ProtectionSettings("", "b", limited).problem)
        assertNull(ProtectionSettings("a", "").problem)
        assertFalse("hunter2" in ProtectionSettings("hunter2", "hunter2").toString())
    }

    private val good = SignatureReport(
        "Signature1", State.Intact, "Ann", "CA", trusted = true, revoked = false, expired = false,
        changes = Changes.None, signedAt = null, reason = null, location = null, certificate = null,
    )

    @Test
    fun theWorstSignatureDecides() {
        assertNull(SignatureVerdict.of(emptyList()))
        assertEquals(SignatureVerdict.Trusted, SignatureVerdict.of(listOf(good, good.copy(changes = Changes.Allowed))))
        val cases = mapOf(
            good.copy(trusted = false) to SignatureVerdict.UnknownSigner,
            good.copy(expired = true) to SignatureVerdict.Uncertain,
            good.copy(state = State.Unknown) to SignatureVerdict.Uncertain,
            good.copy(state = State.Broken) to SignatureVerdict.Invalid,
            good.copy(revoked = true) to SignatureVerdict.Invalid,
            good.copy(changes = Changes.NotAllowed) to SignatureVerdict.Invalid,
        )
        for ((report, verdict) in cases) assertEquals(verdict, SignatureVerdict.of(listOf(good, report, good)))
    }

    @Test
    fun paperIsTakenOutOfAPhoto() {
        val width = 30
        val height = 20
        fun photo(ink: Int) = SignatureArt.Picture(
            width, height,
            ByteArray(width * height * 4) { at ->
                val x = at / 4 % width
                val y = at / 4 / width
                val shade = if (x in 10..19 && y in 5..7) ink else 215 + (x + y) % 10
                (if (at % 4 == 3) 255 else shade).toByte()
            },
        )
        val art = assertNotNull(photo(30).withoutPaper())
        assertEquals(10 to 3, art.width to art.height)
        assertEquals(255, art.rgba[3].toInt() and 0xFF)
        assertNull(photo(200).withoutPaper())
    }

    @Test
    fun inkIsTrimmedToItsStrokes() {
        val ink = SignatureArt.Ink(listOf(listOf(InkPoint(50f, 40f), InkPoint(90f, 60f))), 300f, 200f, 4f, 0)
        val trimmed = assertNotNull(ink.trimmed())
        assertEquals(48f to 28f, trimmed.width to trimmed.height)
        assertEquals(InkPoint(4f, 4f), trimmed.strokes.first().first())
        assertNull(ink.copy(strokes = emptyList()).trimmed())
    }
}
