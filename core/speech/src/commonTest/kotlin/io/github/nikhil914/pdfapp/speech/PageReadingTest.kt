package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import io.github.nikhil914.pdfapp.domain.ViewRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A page as an engine reports it: letters 6 wide and 10 high, spaces without a box, a break after each line. */
private class PageSketch(rotation: PageRotation = PageRotation.None) {
    private val geometry = PageGeometry(PdfRect(20f, 10f, 620f, 810f), rotation)
    private val mapper = CoordinateMapper(geometry, 1f)
    private val text = StringBuilder()
    private val boxes = ArrayList<PdfRect?>()

    fun line(content: String, x: Float, y: Float, scale: Float = 1f, rightToLeft: Boolean = false) =
        row(y, x to content, scale = scale, rightToLeft = rightToLeft)

    /** Several stretches that the engine takes for one line. */
    fun row(y: Float, vararg parts: Pair<Float, String>, scale: Float = 1f, rightToLeft: Boolean = false) = apply {
        if (text.isNotEmpty() && text.last() != '\u0002') add("\r\n")
        parts.forEachIndexed { index, (x, content) ->
            if (index > 0) add(" ")
            place(content, x, y, scale, rightToLeft)
        }
    }

    /** Goes on on the same line. */
    fun append(content: String, x: Float, y: Float, rightToLeft: Boolean) {
        if (text.isNotEmpty()) add(" ")
        place(content, x, y, 1f, rightToLeft)
    }

    private fun place(content: String, x: Float, y: Float, scale: Float, rightToLeft: Boolean) = content.forEachIndexed { column, char ->
        val left = if (rightToLeft) x - (column + 1) * 6f * scale else x + column * 6f * scale
        text.append(char)
        boxes += if (char <= ' ') null else mapper.toPdf(ViewRect(left, y, left + 6f * scale, y + 10f * scale))
    }

    fun lines(x: Float, y: Float, vararg contents: String, rightToLeft: Boolean = false) = apply {
        contents.forEachIndexed { index, content -> line(content, x, y + index * 14f, rightToLeft = rightToLeft) }
    }

    private fun add(generated: String) {
        text.append(generated)
        repeat(generated.length) { boxes += null }
    }

    fun build() = SpeechPage(PageText(text.toString(), boxes), geometry)
}

class PageReadingTest {
    private val left = arrayOf(
        "The river rises in the north and",
        "runs past three small towns before",
        "it meets the sea. Every spring the",
        "water covers the fields for a week.",
    )
    private val right = arrayOf(
        "Boats came up from the harbour with",
        "salt and tools and went back down",
        "with wool. The last of them sailed",
        "long before the railway was built.",
    )
    private val leftSpoken = listOf(
        "The river rises in the north and runs past three small towns before it meets the sea.",
        "Every spring the water covers the fields for a week.",
    )
    private val rightSpoken = listOf(
        "Boats came up from the harbour with salt and tools and went back down with wool.",
        "The last of them sailed long before the railway was built.",
    )

    private fun sketch(rotation: PageRotation = PageRotation.None, draw: PageSketch.() -> Unit) = PageSketch(rotation).apply(draw).build()

    private fun PageReading.spoken() = sentences.map { it.text }

    private fun read(page: SpeechPage) = readPage(0, mapOf(0 to page)).spoken()

    @Test
    fun joinsTheLinesOfAParagraph() {
        assertEquals(leftSpoken, read(sketch { lines(50f, 100f, *left) }))
    }

    @Test
    fun readsColumnsOneAfterTheOther() {
        val byColumn = sketch {
            lines(50f, 100f, *left)
            lines(300f, 100f, *right)
        }
        assertEquals(leftSpoken + rightSpoken, read(byColumn))
        val byRow = sketch { for (index in left.indices) row(100f + index * 14f, 50f to left[index], 300f to right[index]) }
        assertEquals(leftSpoken + rightSpoken, read(byRow))
    }

    @Test
    fun readsColumnsThatDoNotLineUp() {
        val page = sketch {
            lines(300f, 107f, *right)
            lines(50f, 100f, *left)
        }
        assertEquals(leftSpoken + rightSpoken, read(page))
    }

    @Test
    fun aHeadingOverBothColumnsComesFirst() {
        val page = sketch {
            line("A Short History of the River and Its Towns", 120f, 70f)
            lines(50f, 100f, *left)
            lines(300f, 100f, *right)
            line("What Came After the Boats Were Gone", 140f, 180f)
            lines(50f, 210f, *right)
            lines(300f, 210f, *left)
        }
        val expected = listOf("A Short History of the River and Its Towns") + leftSpoken + rightSpoken +
            "What Came After the Boats Were Gone" + rightSpoken + leftSpoken
        assertEquals(expected, read(page))
    }

    @Test
    fun readsThreeColumns() {
        val columns = List(3) { column -> List(5) { line -> "in ${'a' + column} we go ${line + 1} on" } }
        val page = sketch { for (line in 0..4) row(100f + line * 14f, *Array(3) { 40f + it * 150f to columns[it][line] }) }
        assertEquals(listOf(columns.flatten().joinToString(" ")), read(page))
    }

    @Test
    fun aTableStaysRowByRow() {
        val rows = listOf(
            listOf("Name", "Born", "Town"), listOf("Ada", "1815", "London"), listOf("Karl", "1777", "Brunswick"),
            listOf("Emmy", "1882", "Erlangen"), listOf("Kurt", "1906", "Brno"),
        )
        val expected = rows.map { it.joinToString(" ") }
        val byRow = sketch { rows.forEachIndexed { index, row -> row(100f + index * 14f, 50f to row[0], 200f to row[1], 350f to row[2]) } }
        assertEquals(expected, read(byRow))
        val byColumn = sketch { for (column in 0..2) lines(50f + column * 150f, 100f, *rows.map { it[column] }.toTypedArray()) }
        assertEquals(expected, read(byColumn))
    }

    @Test
    fun cellsWithPhrasesAreNotColumns() {
        val rows = listOf(
            "Open the front door" to "Turn the brass key twice", "Light the big stove" to "Use dry wood only",
            "Air the upper rooms" to "Leave windows on the latch", "Feed the grey cat" to "Half a tin each morning",
        )
        val page = sketch { rows.forEachIndexed { index, (what, how) -> row(100f + index * 14f, 50f to what, 300f to how) } }
        assertEquals(rows.map { (what, how) -> "$what $how" }, read(page))
    }

    @Test
    fun aSpreadOutLineIsNotATableRow() {
        val page = sketch {
            line("The keeper climbed the stairs of the", 50f, 100f)
            row(114f, 50f to "lighthouse", 137f to "every", 194f to "evening", 263f to "x.")
            line("Nobody ever counted them aloud there.", 50f, 128f)
        }
        assertEquals(
            listOf("The keeper climbed the stairs of the lighthouse every evening x.", "Nobody ever counted them aloud there."),
            read(page),
        )
    }

    private fun bookPage(header: String, footer: String, vararg body: String) = sketch {
        line(header, 200f, 30f)
        lines(50f, 100f, *body)
        line(footer, 300f, 770f)
    }

    @Test
    fun leavesOutRunningHeadersAndPageNumbers() {
        val pages = mapOf(
            0 to bookPage("The Lighthouse", "11", *left),
            1 to bookPage("Chapter 3: The River", "12", *right),
            2 to bookPage("The Lighthouse", "13", *left),
            3 to bookPage("Chapter 3: The River", "14", *right),
        )
        assertEquals(leftSpoken, readPage(0, pages).spoken())
        assertEquals(rightSpoken, readPage(1, pages).spoken())
        assertEquals(leftSpoken, readPage(2, pages).spoken())
    }

    @Test
    fun numbersInAHeaderMayCountUp() {
        val pages = (0..2).associateWith { bookPage("Annual Report, page ${it + 9} of 40", "x${it + 1} Ltd", *left) }
        assertEquals(leftSpoken, readPage(1, pages).spoken())
    }

    @Test
    fun aPageOnItsOwnLosesOnlyItsNumber() {
        for (number in listOf("12", "- 12 -", "Page 3 of 10", "3/10", "xiv", "Seite 7")) {
            assertEquals(listOf("The Lighthouse") + leftSpoken, read(bookPage("The Lighthouse", number, *left)), number)
        }
        for (other in listOf("Room 12", "3.5", "Total 1200")) {
            assertEquals(leftSpoken + other, read(bookPage("12", other, *left)), other)
        }
    }

    @Test
    fun rowsOfATableAreNoFooter() {
        fun page(first: Int) = sketch {
            lines(50f, 100f, *left)
            for (row in 0..3) row(728f + row * 14f, 50f to "Item", 200f to "${first + row * 7}", 350f to "${first * 3 + row * 11}")
        }
        val pages = mapOf(0 to page(10), 1 to page(55))
        assertEquals("Item 31 63", readPage(0, pages).spoken().last())
        assertEquals("Item 76 198", readPage(1, pages).spoken().last())
    }

    @Test
    fun bodyTextThatRepeatsElsewhereStays() {
        val pages = mapOf(0 to sketch { lines(50f, 300f, *left) }, 1 to sketch { lines(50f, 300f, *left) })
        assertEquals(leftSpoken, readPage(0, pages).spoken())
    }

    @Test
    fun aPageOfOnlyAHeaderIsRead() {
        val pages = (0..1).associateWith { sketch { line("This page is left blank", 200f, 30f) } }
        assertEquals(listOf("This page is left blank"), readPage(0, pages).spoken())
    }

    @Test
    fun joinsHyphenatedWords() {
        val page = sketch {
            lines(50f, 100f, "A well-known light-", "house on the coast of a state-of-", "the-art country, seen by e-", "mail from Jean-")
            line("Paul and pre- and post-", 50f, 156f)
            line("war sai\u00ADlors.", 50f, 170f)
        }
        assertEquals(
            "A well-known lighthouse on the coast of a state-of-the-art country, seen by e-mail from Jean-Paul and pre- and postwar sailors.",
            read(page).single(),
        )
    }

    @Test
    fun joinsWordsWhereTheEngineMarksTheHyphen() {
        val page = sketch {
            line("The old light\u0002", 50f, 100f)
            line("house is gone but the soft\u00AD", 50f, 114f)
            line("ware is not", 50f, 128f)
        }
        assertEquals(listOf("The old lighthouse is gone but the software is not"), read(page))
    }

    @Test
    fun spreadsLigaturesAndDropsWhatCannotBeSpoken() {
        val page = sketch { line("The \uFB01rst o\uFB03ce\uFFFD \u0007was  \uE001 empty", 50f, 100f) }
        val sentence = readPage(0, mapOf(0 to page)).sentences.single()
        assertEquals("The first office was empty", sentence.text)
        assertEquals(sentence.placeOf(4), sentence.placeOf(5))
        assertEquals(TextPosition(0, 4), sentence.placeOf(4))
        assertEquals(TextPosition(0, 5), sentence.placeOf(6))
    }

    @Test
    fun dropsDotLeadersAndRules() {
        val page = sketch {
            line("Introduction ........ 5", 50f, 100f)
            line("________________", 50f, 128f)
            line("The River . . . . . . 12", 50f, 156f)
        }
        assertEquals(listOf("Introduction 5", "The River 12"), read(page))
    }

    @Test
    fun paragraphsEndSentences() {
        val page = sketch {
            line("The River", 50f, 60f, scale = 1.6f)
            lines(50f, 100f, "It rises in the north and runs past", "three small towns")
            lines(50f, 142f, "Every spring it covers the fields", "for a week or two")
        }
        assertEquals(
            listOf(
                "The River", "It rises in the north and runs past three small towns",
                "Every spring it covers the fields for a week or two",
            ),
            read(page),
        )
    }

    @Test
    fun anIndentBeginsAParagraph() {
        val page = sketch {
            line("It rises in the north and runs past", 70f, 100f)
            lines(50f, 114f, "three small towns and a mill that is", "old")
            line("Every spring it covers the fields and", 70f, 142f)
            line("leaves them wet", 50f, 156f)
        }
        assertEquals(
            listOf(
                "It rises in the north and runs past three small towns and a mill that is old",
                "Every spring it covers the fields and leaves them wet",
            ),
            read(page),
        )
    }

    @Test
    fun aLargeFirstLetterBelongsToItsWord() {
        val page = sketch {
            line("O", 50f, 100f, scale = 3.8f)
            lines(76f, 100f, "nce there was a lighthouse on", "the coast, and nobody knew who", "had built it.")
            line("It was always lit.", 50f, 142f)
        }
        val first = "Once there was a lighthouse on the coast, and nobody knew who had built it."
        assertEquals(listOf(first, "It was always lit."), read(page))
    }

    @Test
    fun listItemsAreReadWithoutBullets() {
        val page = sketch {
            line("Bring these things with you when you go", 50f, 100f)
            line("• a lamp", 60f, 114f)
            line("• a rope that is long enough to reach", 60f, 128f)
            line("the ground", 72f, 142f)
            line("1. Tie the rope", 60f, 156f)
            line("2. Climb down", 60f, 170f)
        }
        assertEquals(
            listOf(
                "Bring these things with you when you go",
                "a lamp",
                "a rope that is long enough to reach the ground",
                "1. Tie the rope",
                "2. Climb down",
            ),
            read(page),
        )
    }

    @Test
    fun aNumberAtTheStartOfALineIsNotAlwaysAListItem() {
        val page = sketch {
            line("The first of the boats came up in the year of", 50f, 100f)
            line("12. It was seen again in the drawing of Fig.", 50f, 114f)
            line("3. After that nobody saw any of them again.", 50f, 128f)
        }
        assertEquals(
            listOf(
                "The first of the boats came up in the year of 12.",
                "It was seen again in the drawing of Fig. 3.",
                "After that nobody saw any of them again.",
            ),
            read(page),
        )
    }

    private val opening = sketch { lines(50f, 100f, "The river rises in the north. Every", "spring the water of the river comes") }
    private val rest = sketch { lines(50f, 100f, "over the fields and stays. Nobody", "minds it very much.") }

    @Test
    fun aSentenceRunsOnToTheNextPage() {
        val pages = mapOf(3 to opening, 4 to rest)
        val first = readPage(3, pages)
        assertTrue(first.runsOn)
        assertEquals(
            listOf("The river rises in the north.", "Every spring the water of the river comes over the fields and stays."),
            first.spoken(),
        )
        assertEquals(setOf(3, 4), first.sentences.last().stretches().keys)
        val second = readPage(4, pages)
        assertFalse(second.runsOn)
        assertEquals(listOf("Nobody minds it very much."), second.spoken())
        assertEquals(listOf("over the fields and stays.", "Nobody minds it very much."), readPage(4, pages, fromHere = true).spoken())
    }

    @Test
    fun aHyphenatedWordRunsOnToTheNextPage() {
        val pages = mapOf(
            0 to sketch { lines(50f, 100f, "They all went up to see the light-") },
            1 to sketch { lines(50f, 100f, "house. It was closed.") },
        )
        assertEquals(listOf("They all went up to see the lighthouse."), readPage(0, pages).spoken())
        assertEquals(listOf("It was closed."), readPage(1, pages).spoken())
    }

    @Test
    fun runsOnAcrossHeadersAndPageNumbers() {
        val pages = (0..4).associateWith {
            val header = if (it % 2 == 0) "The Lighthouse" else "The River"
            bookPage(header, "${it + 1}", "went on that day. In the morning the", "keeper of the light came down and he")
        }
        for (page in 1..2) {
            val reading = readPage(page, pages.filterKeys { it in page - 2..page + 2 })
            assertTrue(reading.runsOn)
            assertEquals(listOf("In the morning the keeper of the light came down and he went on that day."), reading.spoken())
        }
        assertFalse(readPage(4, pages).runsOn)
    }

    @Test
    fun aFinishedPageDoesNotRunOn() {
        val pages = mapOf(0 to rest, 1 to rest, 2 to sketch { lines(50f, 100f, "Next chapter begins here.") })
        assertFalse(readPage(0, pages).runsOn)
        assertEquals("over the fields and stays.", readPage(1, pages).spoken().first())
        val heading = mapOf(0 to opening, 1 to pages.getValue(2))
        assertFalse(readPage(0, heading).runsOn)
        assertEquals(listOf("Next chapter begins here."), readPage(1, heading).spoken())
    }

    @Test
    fun everyPartOfASentenceOverManyPagesIsReadOnce() {
        val pages = (0..3).associateWith { page ->
            sketch { lines(50f, 100f, "part $page of a sentence that never seems", "to come to any end and goes on") }
        }
        val sentences = (0..3).flatMap { readPage(it, pages).sentences }
        val spoken = sentences.flatMap { sentence -> sentence.text.indices.mapNotNull(sentence::placeOf) }
        assertEquals(spoken.size, spoken.toSet().size)
        for ((page, content) in pages) {
            val text = content.text.text
            assertEquals(text.count { it.isLetterOrDigit() }, spoken.count { it.page == page && text[it.index].isLetterOrDigit() })
        }
    }

    @Test
    fun footnotesWaitForTheTextAboveThem() {
        val page = sketch {
            lines(50f, 400f, *left)
            line("One summer the old mill which nobody", 50f, 456f)
            line("1 The mill burned down in 1911.", 50f, 500f, scale = 0.8f)
            lines(300f, 400f, "had seen for years came to light.", *right)
        }
        assertEquals(
            leftSpoken + "One summer the old mill which nobody had seen for years came to light." + rightSpoken +
                "1 The mill burned down in 1911.",
            read(page),
        )
    }

    @Test
    fun rotatedPagesReadTheSame() {
        for (rotation in PageRotation.entries) {
            val page = sketch(rotation) {
                lines(300f, 100f, *right)
                lines(50f, 100f, *left)
            }
            assertEquals(leftSpoken + rightSpoken, read(page), rotation.name)
        }
    }

    /** Text drawn sideways on a page that is not turned. */
    @Test
    fun sidewaysTextIsRead() {
        val turned = sketch(PageRotation.Clockwise90) {
            lines(50f, 100f, *left)
            lines(300f, 100f, *right)
        }
        val page = SpeechPage(turned.text, PageGeometry(turned.geometry.box, PageRotation.None))
        assertEquals(leftSpoken + rightSpoken, read(page))
    }

    @Test
    fun rightToLeftScriptsStartWithTheRightColumn() {
        val first = arrayOf("זהו משפט ראשון בעברית שנכתב", "כדי לבדוק את סדר הקריאה של", "העמוד הזה עם שני טורים.")
        val second = arrayOf("הטור השני בא אחרי הטור שמימין", "וגם הוא ארוך מספיק כדי להיות", "טקסט רץ ולא טבלה קטנה.")
        val page = sketch {
            lines(270f, 100f, *second, rightToLeft = true)
            lines(550f, 100f, *first, rightToLeft = true)
        }
        assertEquals(listOf(first.joinToString(" "), second.joinToString(" ")), read(page))
    }

    /** Some engines give the words of such a line from left to right. */
    @Test
    fun rightToLeftWordsAreReadFromTheRight() {
        val line = "זהו משפט עם ABC def ועוד 25 מילים."
        val page = sketch {
            append("מילים.", 412f, 100f, rightToLeft = true)
            append("25", 418f, 100f, rightToLeft = false)
            append("ועוד", 460f, 100f, rightToLeft = true)
            append("ABC", 466f, 100f, rightToLeft = false)
            append("def", 490f, 100f, rightToLeft = false)
            append("עם", 526f, 100f, rightToLeft = true)
            append("משפט", 556f, 100f, rightToLeft = true)
            append("זהו", 580f, 100f, rightToLeft = true)
        }
        assertEquals(listOf(line), read(page))
    }

    @Test
    fun aPageWithoutTextSaysSo() {
        val empty = SpeechPage(PageText.Empty, PageGeometry(PdfRect(0f, 0f, 100f, 100f), PageRotation.None))
        val reading = readPage(0, mapOf(0 to empty, 1 to rest))
        assertFalse(reading.hasText)
        assertTrue(reading.sentences.isEmpty())
        assertFalse(readPage(5, mapOf(0 to rest)).hasText)
        assertFalse(readPage(0, mapOf(0 to sketch { line("***", 50f, 100f) })).hasText)
    }

    @Test
    fun textWithoutBoxesIsReadAsItComes() {
        val text = "The river rises in the\nnorth. It is cold."
        val page = SpeechPage(PageText(text, List(text.length) { null }), PageGeometry(PdfRect(0f, 0f, 600f, 800f), PageRotation.None))
        assertEquals(listOf("The river rises in the north.", "It is cold."), read(page))
    }

    @Test
    fun placesPointToTheCharactersSpoken() {
        val pages = mapOf(
            0 to bookPage("The Lighthouse", "1", *left, "Then they saw the \uFB01ne light-"),
            1 to bookPage("The Lighthouse", "2", "house and went home.", *right),
        )
        for (page in pages.keys) {
            for (sentence in readPage(page, pages).sentences) {
                sentence.text.forEachIndexed { index, char ->
                    val place = sentence.placeOf(index)
                    if (place == null) {
                        assertEquals(' ', char)
                    } else {
                        val source = pages.getValue(place.page).text.text[place.index]
                        assertTrue(source == char || source == '\uFB01' && char in "fi", "$char at $place")
                    }
                }
                val order = sentence.text.indices.mapNotNull(sentence::placeOf)
                assertEquals(order.sorted(), order)
            }
        }
    }

    @Test
    fun readsOnlyTheSelection() {
        val pages = mapOf(0 to bookPage("The Lighthouse", "1", *left), 1 to bookPage("The Lighthouse", "2", *right))
        fun position(page: Int, word: String) = TextPosition(page, pages.getValue(page).text.text.indexOf(word))
        val inside = TextSelection(position(0, "past"), position(0, "Every") + 4)
        assertEquals(listOf("past three small towns before it meets the sea.", "Every"), readSelection(inside, pages).map { it.text })
        val across = TextSelection(position(1, "Boats") + 4, position(0, "for a week"))
        assertEquals(listOf("for a week.", "1", "The Lighthouse", "Boats"), readSelection(across, pages).map { it.text })
    }

    @Test
    fun aSelectedSentenceContinuesOnTheNextPage() {
        val start = TextPosition(3, opening.text.text.indexOf("comes"))
        val selection = TextSelection(start, TextPosition(4, rest.text.text.indexOf("Nobody") - 1))
        assertEquals(listOf("comes over the fields and stays."), readSelection(selection, mapOf(3 to opening, 4 to rest)).map { it.text })
    }

    private operator fun TextPosition.plus(count: Int) = copy(index = index + count)
}
