package io.github.nikhil914.pdfapp.assist

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.HiddenLine
import io.github.nikhil914.pdfapp.engine.HiddenWord
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.RenderPriority
import kotlin.math.roundToInt

/**
 * Whether [page] may show text that is not in the file as text. A scan often has a few real letters
 * on it, such as a page number stamped on later.
 */
suspend fun PdfDocumentHandle.looksScanned(page: Int): Boolean {
    val letters = text(page, RenderPriority.Background).text.count { !it.isWhitespace() }
    if (letters == 0) return true
    if (letters > FEW_LETTERS) return false
    val box = geometry(page).box
    val covered = imageBounds(page).sumOf { picture ->
        val width = minOf(picture.right, box.right) - maxOf(picture.left, box.left)
        val height = minOf(picture.top, box.top) - maxOf(picture.bottom, box.bottom)
        (width.coerceAtLeast(0f) * height.coerceAtLeast(0f)).toDouble()
    }
    return covered > box.width * box.height * MOST_OF_PAGE
}

/** Reads [page] and returns what the file does not hold as text yet. Annotations of the page are hidden from then on. */
suspend fun OcrProvider.readPage(document: PdfDocumentHandle, page: Int): List<HiddenLine> {
    document.hideAnnotations(page, EVERY_ANNOTATION)
    val geometry = document.geometry(page)
    val size = geometry.displaySize
    val scale = minOf(PIXELS_PER_POINT, LONGEST_SIDE / maxOf(size.width, size.height))
    val image = document.render(
        page,
        (size.width * scale).roundToInt().coerceAtLeast(1),
        (size.height * scale).roundToInt().coerceAtLeast(1),
        priority = RenderPriority.Background,
    )
    val known = document.text(page, RenderPriority.Background).shownIn(geometry)
    return read(image, scale, languages()).lines.mapNotNull { line ->
        val words = line.words.map { word ->
            val box = word.box
            HiddenWord(word.text, ViewRect(box.left / scale, box.top / scale, box.right / scale, box.bottom / scale), word.rightToLeft)
        }.filter { word -> word.text.isNotBlank() && known.none { ViewPoint((it.left + it.right) / 2, (it.top + it.bottom) / 2) in word.box } }
        if (words.isEmpty()) null else HiddenLine(words)
    }
}

private fun PageText.shownIn(geometry: PageGeometry): List<ViewRect> {
    val mapper = CoordinateMapper(geometry, 1f)
    return text.indices.mapNotNull { index -> if (text[index].isWhitespace()) null else box(index)?.let(mapper::toView) }
}

private const val FEW_LETTERS = 200
private const val MOST_OF_PAGE = 0.5

/** 200 dots per inch, at which letters of the smallest print are still told apart. */
private const val PIXELS_PER_POINT = 200 / 72f

/** Keeps the picture of a poster small enough for a phone. */
private const val LONGEST_SIDE = 3400f
private val EVERY_ANNOTATION = (0 until 2000).toSet()
