package io.github.nikhil914.pdfapp.assist

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.RasterImage

/**
 * Reads text from a picture of a page. The app comes with one that works offline; others plug in here
 * without the engine or the screens knowing which it is.
 */
interface OcrProvider {
    val name: String

    /** Whether pictures leave this device. The user must agree before one that does is used. */
    val sendsDataAway: Boolean

    /** Languages ready to use, as BCP 47 tags such as "en" or "zh-Hans". */
    suspend fun languages(): List<String>

    /**
     * Reads [image], a whole page drawn upright. [pixelsPerPoint] tells how large its letters are.
     *
     * @throws AssistException when it cannot be read
     */
    suspend fun read(image: RasterImage, pixelsPerPoint: Float, languages: List<String>): RecognizedPage

    /** Frees the memory held for reading. The next [read] takes it again. */
    suspend fun release() = Unit
}

/** Lines in reading order. */
class RecognizedPage(val lines: List<RecognizedLine>)

/** Words in reading order. */
class RecognizedLine(val words: List<RecognizedWord>)

/** [box] is in pixels of the picture. [confidence] runs from 0 to 1. */
class RecognizedWord(val text: String, val box: ViewRect, val confidence: Float, val rightToLeft: Boolean = false)

/**
 * The recognised text in the form the engine reports real text, so search and selection work on it.
 * Providers give a box per word; letters share it evenly.
 */
fun RecognizedPage.toPageText(geometry: PageGeometry, pixelsPerPoint: Float): PageText {
    val mapper = CoordinateMapper(geometry, pixelsPerPoint)
    val text = StringBuilder()
    val boxes = ArrayList<PdfRect?>()
    for (line in lines) {
        val words = line.words.filter { it.text.isNotBlank() }
        if (words.isEmpty()) continue
        if (text.isNotEmpty()) {
            text.append('\n')
            boxes += null
        }
        words.forEachIndexed { index, word ->
            if (index > 0) {
                text.append(' ')
                boxes += null
            }
            val step = word.box.width / word.text.length
            word.text.forEachIndexed { position, letter ->
                val place = if (word.rightToLeft) word.text.length - 1 - position else position
                val left = word.box.left + step * place
                text.append(letter)
                boxes += mapper.toPdf(ViewRect(left, word.box.top, left + step, word.box.bottom))
            }
        }
    }
    return PageText(text.toString(), boxes)
}
