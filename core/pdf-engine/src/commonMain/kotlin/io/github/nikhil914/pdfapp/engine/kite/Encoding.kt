package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.core.compression.Zlib
import kotlin.math.absoluteValue
import kotlin.math.round
import kotlin.random.Random

/** Random numbers fit for keys and passwords. */
internal expect val secureRandom: Random

internal expect fun currentTimeMillis(): Long

/** The two-byte form PDF uses for text beyond ASCII, with its byte order mark. */
internal fun utf16(text: String): ByteArray {
    val bytes = ByteArray(2 + text.length * 2)
    bytes[0] = 0xFE.toByte()
    bytes[1] = 0xFF.toByte()
    text.forEachIndexed { index, char ->
        bytes[2 + index * 2] = (char.code shr 8).toByte()
        bytes[3 + index * 2] = char.code.toByte()
    }
    return bytes
}

/** One letter for each byte, so that patterns can be looked for in content that is not all text. */
internal fun ByteArray.toLatin1(): String {
    val letters = CharArray(size) { (this[it].toInt() and 0xFF).toChar() }
    return letters.concatToString()
}

/** Windows code page 1252, which the standard PDF fonts are written in. */
internal object WinAnsi {
    /** What 0x80 to 0x9F stand for, with U+FFFD for the unused ones. All other codes are the same in Unicode. */
    private const val SPECIAL =
        "\u20ac\ufffd\u201a\u0192\u201e\u2026\u2020\u2021\u02c6\u2030\u0160\u2039\u0152\ufffd\u017d\ufffd" +
            "\ufffd\u2018\u2019\u201c\u201d\u2022\u2013\u2014\u02dc\u2122\u0161\u203a\u0153\ufffd\u017e\u0178"

    fun canEncode(char: Char): Boolean = codeOf(char) != null

    /** Letters without a code become question marks. */
    fun encode(text: String): ByteArray = ByteArray(text.length) { (codeOf(text[it]) ?: '?'.code).toByte() }

    private fun codeOf(char: Char): Int? = when {
        char.code < 0x80 || char.code in 0xA0..0xFF -> char.code
        char == '\ufffd' -> null
        else -> SPECIAL.indexOf(char).takeIf { it >= 0 }?.plus(0x80)
    }
}

internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

internal fun deflate(data: ByteArray): ByteArray = Zlib.encode(data)

/** Four decimals are finer than any printer, and PDF does not allow exponents. */
internal fun rounded(value: Double): Double = units(value) / UNIT.toDouble()

/** [rounded], written without exponent and without zeros at the end. */
internal fun decimal(value: Double): String {
    val units = units(value)
    val fraction = (units % UNIT).absoluteValue.toString().padStart(4, '0').trimEnd('0')
    val whole = (units / UNIT).absoluteValue.toString()
    return (if (units < 0) "-" else "") + whole + if (fraction.isEmpty()) "" else ".$fraction"
}

private fun units(value: Double): Long {
    require(value.isFinite()) { "not a number a PDF can hold: $value" }
    return round(value * UNIT).toLong()
}

private const val UNIT = 10_000L
