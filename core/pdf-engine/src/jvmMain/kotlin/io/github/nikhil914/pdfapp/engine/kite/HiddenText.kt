package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.HiddenLine
import io.github.nikhil914.pdfapp.engine.HiddenWord
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfString
import io.github.yuroyami.kitepdf.writer.PdfEditor
import io.github.yuroyami.kitepdf.writer.PdfStreams

/**
 * Text drawn in the invisible mode of PDF with a font whose only letter is blank. That letter
 * is a line without width from corner to corner of its box, because PDFium measures letters by their
 * outlines. Character codes are UTF-16, so the one small font covers all scripts.
 */
@OptIn(KiteRawApi::class)
internal object HiddenText {
    /** Shares of the font size, as the font file has them too. */
    private const val LETTER_WIDTH = 0.5
    private const val DESCENT = 0.2

    fun content(lines: List<HiddenLine>, font: String, pageHeight: Float): String = buildString {
        append("BT 3 Tr\n")
        for (line in lines) {
            val words = line.words.filter { it.text.isNotEmpty() && it.box.width > 0 && it.box.height > 0 }
            words.forEachIndexed { index, word ->
                val size = word.box.height.toDouble()
                val stretch = 100 * word.box.width / (word.text.length * LETTER_WIDTH * size)
                val baseline = pageHeight - word.box.bottom + size * DESCENT
                append("/$font ${number(size)} Tf ${number(stretch)} Tz 1 0 0 1 ${number(word.box.left.toDouble())} ${number(baseline)} Tm <")
                // The space belongs to the word before it, or programs that ignore gaps would join words.
                val shown = word.shown() + if (index < words.lastIndex) " " else ""
                for (letter in shown) append(letter.code.toString(16).padStart(4, '0'))
                append("> Tj\n")
            }
        }
        append("ET\n")
    }

    /** PDF text goes from left to right on the page, whichever way it is read. */
    private fun HiddenWord.shown(): String = if (rightToLeft) text.reversed() else text

    private fun number(value: Double): String = (Math.round(value * 1000) / 1000.0).toBigDecimal().toPlainString()

    fun addFont(editor: PdfEditor): PdfReference {
        val file = checkNotNull(javaClass.getResourceAsStream("/fonts/Invisible.ttf")) { "missing font" }.use { it.readBytes() }
        val name = PdfName("AAAAAA+Invisible")
        val descriptor = editor.addObject(
            dictionary(
                "Type" to PdfName("FontDescriptor"),
                "FontName" to name,
                "Flags" to PdfInt(4),
                "FontBBox" to numbers(0.0, -200.0, 500.0, 800.0),
                "ItalicAngle" to PdfInt(0),
                "Ascent" to PdfInt(800),
                "Descent" to PdfInt(-200),
                "CapHeight" to PdfInt(800),
                "StemV" to PdfInt(80),
                "FontFile2" to editor.addObject(PdfStreams.flate(file, mapOf("Length1" to PdfInt(file.size.toLong())))),
            ),
        )
        // Every code shows glyph 1, the blank one.
        val glyphs = ByteArray(2 * 65536) { (it and 1).toByte() }
        val letters = editor.addObject(
            dictionary(
                "Type" to PdfName("Font"),
                "Subtype" to PdfName("CIDFontType2"),
                "BaseFont" to name,
                "CIDSystemInfo" to dictionary(
                    "Registry" to PdfString("Adobe".encodeToByteArray()),
                    "Ordering" to PdfString("Identity".encodeToByteArray()),
                    "Supplement" to PdfInt(0),
                ),
                "FontDescriptor" to descriptor,
                "DW" to PdfInt(500),
                "CIDToGIDMap" to editor.addObject(PdfStreams.flate(glyphs)),
            ),
        )
        return editor.addObject(
            dictionary(
                "Type" to PdfName("Font"),
                "Subtype" to PdfName("Type0"),
                "BaseFont" to name,
                "Encoding" to PdfName("Identity-H"),
                "DescendantFonts" to PdfArray(listOf<PdfObject>(letters)),
                "ToUnicode" to editor.addObject(PdfStreams.flate(codesToText().encodeToByteArray())),
            ),
        )
    }

    /** Says that every code is its own character. A range must not cross into another first byte. */
    private fun codesToText(): String = buildString {
        append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
        append("/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
        append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
        for (group in (0..255).chunked(RANGES_AT_ONCE)) {
            append("${group.size} beginbfrange\n")
            for (first in group) first.toString(16).padStart(2, '0').let { append("<${it}00> <${it}FF> <${it}00>\n") }
            append("endbfrange\n")
        }
        append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
    }

    private const val RANGES_AT_ONCE = 100
}
