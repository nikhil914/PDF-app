package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.yuroyami.kitepdf.core.font.TrueTypeFont
import io.github.yuroyami.kitepdf.writer.EmbeddedFont
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reads a font that ships with the app, by its file name. */
internal expect suspend fun readFontFile(name: String): ByteArray

/** A font shipped with the app, embedded in each file that uses it. */
internal class MarkFont private constructor(bytes: ByteArray) {
    val metrics = TrueTypeFont.parse(bytes)
    val embedded: EmbeddedFont = EmbeddedFont.load(bytes)

    fun width(text: String, size: Float): Float =
        codePoints(text).sumOf { metrics.advanceWidth(metrics.glyphIdForCodePoint(it)) } * size / metrics.unitsPerEm

    /** Letters are placed one by one from left to right, which scripts that join or run leftward do not survive. */
    fun requireCharacters(text: String) {
        val missing = codePoints(text).filter { it != '\n'.code && !canDraw(it) }.distinct()
        if (missing.isNotEmpty()) {
            throw PageEditException(PageEditException.Reason.MissingCharacters, missing.take(MAX_SHOWN).joinToString(" ", transform = ::letter))
        }
    }

    fun canDraw(code: Int): Boolean = metrics.glyphIdForCodePoint(code) != 0 && LEFTWARD.none { code in it }

    companion object {
        /** Share of the font size that lies above the baseline. */
        const val ASCENT = 0.905f
        const val LINE_HEIGHT = 1.2f
        private const val MAX_SHOWN = 10

        /** Hebrew, Arabic and the other scripts written from right to left. */
        private val LEFTWARD = listOf(0x590..0x8FF, 0xFB1D..0xFDFF, 0xFE70..0xFEFF, 0x10800..0x10FFF, 0x1E800..0x1EFFF)

        private val loading = Mutex()
        private val loaded = HashMap<Boolean, MarkFont>()

        suspend fun of(isBold: Boolean): MarkFont = loading.withLock {
            loaded.getOrPut(isBold) { MarkFont(readFontFile(if (isBold) "LiberationSans-Bold.ttf" else "LiberationSans-Regular.ttf")) }
        }
    }
}

internal fun codePoints(text: String): List<Int> = buildList {
    var at = 0
    while (at < text.length) {
        val char = text[at++]
        val next = text.getOrNull(at)
        if (char.isHighSurrogate() && next != null && next.isLowSurrogate()) {
            at++
            add(0x10000 + ((char.code - 0xD800) shl 10) + (next.code - 0xDC00))
        } else {
            add(char.code)
        }
    }
}

private fun letter(code: Int): String =
    if (code < 0x10000) {
        code.toChar().toString()
    } else {
        charArrayOf((0xD800 + ((code - 0x10000) shr 10)).toChar(), (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()).concatToString()
    }
