package io.github.nikhil914.pdfapp.domain

data class MarkStyle(
    /** In points. */
    val size: Float = 12f,
    /** 0xRRGGBB. */
    val color: Int = 0x000000,
    val opacity: Float = 1f,
    val bold: Boolean = false,
)

enum class HeaderSlot(val top: Boolean, val align: MarkAlign) {
    TopLeft(true, MarkAlign.Start),
    TopCenter(true, MarkAlign.Center),
    TopRight(true, MarkAlign.End),
    BottomLeft(false, MarkAlign.Start),
    BottomCenter(false, MarkAlign.Center),
    BottomRight(false, MarkAlign.End),
}

enum class MarkAlign { Start, Center, End }

/** Something drawn onto finished pages. Positions are on the page as shown, from its top left, in points. */
sealed interface PageMark {
    data class Watermark(
        val text: String,
        val style: MarkStyle = MarkStyle(size = 64f, color = 0x808080, opacity = 0.3f, bold = true),
        /** Counterclockwise. */
        val degrees: Float = 45f,
        val behind: Boolean = false,
    ) : PageMark

    /** Texts may hold the tokens of [MarkText]. */
    data class HeaderFooter(
        val texts: Map<HeaderSlot, String>,
        val style: MarkStyle = MarkStyle(size = 10f),
        val margin: Float = 28f,
        val firstNumber: Int = 1,
        val bates: Bates = Bates(),
        val date: String = "",
        val fileName: String = "",
    ) : PageMark

    data class TextBox(
        val text: String,
        val left: Float,
        val top: Float,
        val width: Float,
        val style: MarkStyle = MarkStyle(),
        val align: MarkAlign = MarkAlign.Start,
    ) : PageMark

    /** An image file placed in a box, keeping its proportions. */
    class Picture(val image: ByteArray, val box: ViewRect, val opacity: Float = 1f) : PageMark
}

data class Bates(val prefix: String = "", val suffix: String = "", val digits: Int = 6, val first: Long = 1) {
    fun number(position: Int): String = prefix + (first + position).toString().padStart(digits, '0') + suffix
}

/** Fills in `{page}`, `{pages}`, `{bates}`, `{date}` and `{file}`. */
object MarkText {
    val tokens = listOf("{page}", "{pages}", "{bates}", "{date}", "{file}")

    /** [position] counts the marked pages from zero; [total] is how many there are. */
    fun expand(text: String, mark: PageMark.HeaderFooter, position: Int, total: Int): String = TOKEN.replace(text) { found ->
        when (found.groupValues[1]) {
            "page" -> (mark.firstNumber + position).toString()
            "pages" -> (mark.firstNumber + total - 1).toString()
            "bates" -> mark.bates.number(position)
            "date" -> mark.date
            else -> mark.fileName
        }
    }

    /** Breaks [text] into lines no wider than [width], inside a word only when the word alone is wider. */
    fun wrap(text: String, width: Float, measure: (String) -> Float): List<String> =
        text.replace("\r\n", "\n").split('\n').flatMap { wrapParagraph(it, width, measure) }

    private fun wrapParagraph(text: String, width: Float, measure: (String) -> Float): List<String> {
        val lines = ArrayList<String>()
        var line = ""
        for (word in text.split(' ')) {
            val joined = if (line.isEmpty()) word else "$line $word"
            if (measure(joined) <= width) {
                line = joined
                continue
            }
            if (line.isNotEmpty()) lines += line
            line = word
            while (line.length > 1 && measure(line) > width) {
                var end = line.length - 1
                while (end > 1 && measure(line.substring(0, end)) > width) end--
                if (line[end - 1].isHighSurrogate()) end = if (end > 1) end - 1 else end + 1
                if (end >= line.length) break
                lines += line.substring(0, end)
                line = line.substring(end)
            }
        }
        lines += line
        return lines
    }

    private val TOKEN = Regex("""\{(page|pages|bates|date|file)\}""")
}
