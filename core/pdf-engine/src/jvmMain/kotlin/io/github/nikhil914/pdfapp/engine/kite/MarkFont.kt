package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.yuroyami.kitepdf.core.font.TrueTypeFont
import io.github.yuroyami.kitepdf.writer.EmbeddedFont

/** A font shipped with the app, embedded in each file that uses it. */
internal class MarkFont private constructor(resource: String) {
    private val bytes = checkNotNull(javaClass.getResourceAsStream("/fonts/$resource")) { "missing font $resource" }.use { it.readBytes() }
    private val metrics = TrueTypeFont.parse(bytes)
    val embedded: EmbeddedFont = EmbeddedFont.load(bytes)

    fun width(text: String, size: Float): Float {
        var units = 0
        text.codePoints().forEach { units += metrics.advanceWidth(metrics.glyphIdForCodePoint(it)) }
        return units * size / metrics.unitsPerEm
    }

    /** Letters are placed one by one from left to right, which scripts that join or run leftward do not survive. */
    fun requireCharacters(text: String) {
        val missing = LinkedHashSet<String>()
        text.codePoints().forEach { code ->
            if (code != '\n'.code && (metrics.glyphIdForCodePoint(code) == 0 || needsShaping(code))) missing += String(Character.toChars(code))
        }
        if (missing.isNotEmpty()) {
            throw PageEditException(PageEditException.Reason.MissingCharacters, missing.take(MAX_SHOWN).joinToString(" "))
        }
    }

    private fun needsShaping(code: Int): Boolean = when (Character.getDirectionality(code)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        else -> false
    }

    companion object {
        /** Share of the font size that lies above the baseline. */
        const val ASCENT = 0.905f
        const val LINE_HEIGHT = 1.2f
        private const val MAX_SHOWN = 10

        private val regular by lazy { MarkFont("LiberationSans-Regular.ttf") }
        private val bold by lazy { MarkFont("LiberationSans-Bold.ttf") }

        fun of(isBold: Boolean): MarkFont = if (isBold) bold else regular
    }
}
