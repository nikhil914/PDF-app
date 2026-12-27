package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import kotlin.math.abs

/**
 * What is spoken of a page, in reading order.
 *
 * @param runsOn the last sentence goes on on the next page and holds that part too
 * @param hasText the page has text of its own
 */
class PageReading(val sentences: List<Sentence>, val runsOn: Boolean, val hasText: Boolean)

/**
 * @param pages the known pages around [page], itself included, by page number (up to two before and two after).
 * They tell running headers from the text, and hold the rest of a sentence that runs on
 * @param fromHere reading starts on this page, so the end of a sentence begun on the page before is spoken
 * too rather than left to that page
 */
fun readPage(page: Int, pages: Map<Int, SpeechPage>, fromHere: Boolean = false): PageReading {
    val text = pages[page]?.text?.text.orEmpty()
    if (text.none { it.isLetterOrDigit() }) return PageReading(emptyList(), runsOn = false, hasText = false)
    val reader = PageReader(pages)
    val body = reader.body(page, page - REACH..page + REACH)
    val spokenBefore = if (fromHere) null else reader.restOfSentence(page - 1)
    val paragraphs = body.paragraphs.mapTo(ArrayList()) { if (spokenBefore == null) it.passage else it.passage.without(spokenBefore) }
    val rest = reader.restOfSentence(page)
    if (rest != null) paragraphs += paragraphs.removeLastOrNull()?.plus(rest) ?: rest

    val sentences = paragraphs.flatMapTo(ArrayList()) { it.sentences() }
    // Notes at the foot of the page wait for the text above them, but not for the next page.
    val last = if (rest != null) sentences.removeLastOrNull() else null
    body.notes.flatMapTo(sentences) { it.passage.sentences() }
    last?.let(sentences::add)
    return PageReading(sentences.flatMap { it.toSentences() }, runsOn = rest != null, hasText = true)
}

/** The selected characters only, page by page, headers included when they are selected. */
fun readSelection(selection: TextSelection, pages: Map<Int, SpeechPage>): List<Sentence> {
    val paragraphs = ArrayList<Paragraph>()
    for (page in selection.pages) {
        val content = pages[page] ?: continue
        val range = selection.rangeOn(page, content.text.length) ?: continue
        val body = contentOf(content, everything = true).toBody(page, range)
        val onPage = body.paragraphs + body.notes
        val before = paragraphs.lastOrNull()
        val first = onPage.firstOrNull() ?: continue
        if (before != null && before.goesOnIn(first)) {
            paragraphs[paragraphs.lastIndex] = Paragraph(before.passage + first.passage, before.lines + first.lines)
            paragraphs += onPage.drop(1)
        } else {
            paragraphs += onPage
        }
    }
    return paragraphs.flatMap { it.passage.toSentences() }
}

private class PageReader(private val pages: Map<Int, SpeechPage>) {
    private val edges = HashMap<Int, Edges>()
    private val bodies = HashMap<Pair<Int, Set<Piece>>, Body>()

    /** The page without its header and footer, going by the pages in [known]. */
    fun body(page: Int, known: IntRange): Body {
        val content = pages[page]?.content ?: return Body(emptyList(), emptyList())
        val nearby = (page - REACH..page + REACH).filter { it != page && it in known }
            .mapNotNull { other -> edgesOf(other)?.let { abs(other - page) to it } }
        val margins = edgesOf(page)?.margins(nearby).orEmpty()
        return bodies.getOrPut(page to margins) {
            PageContent(content.pieces.filter { it !in margins }, content.height, content.beside).toBody(page, null)
        }
    }

    /**
     * The end of the sentence that begins on [page] and runs on to the next one; null when none does. Both
     * pages have to agree on it, so only those are looked at that are known when either is read.
     */
    fun restOfSentence(page: Int): Passage? {
        val known = page - 1..page + REACH
        val paragraphs = body(page, known).paragraphs
        val before = paragraphs.lastOrNull() ?: return null
        val after = body(page + 1, known).firstOfText() ?: return null
        if (!before.goesOnIn(after)) return null
        // The whole page may be the middle of a sentence. The page before speaks its part of it, so nothing would be left here.
        if (paragraphs.size == 1 && before.passage.sentences().size == 1 && before.startsInside) return null
        val joined = before.passage + after.passage
        val start = joined.text.length - after.passage.text.length
        val end = sentencesIn(joined.text).first { it.last >= start }.last
        return after.passage.slice(0..end - start)
    }

    private fun edgesOf(page: Int): Edges? {
        val content = pages[page]?.content ?: return null
        return edges.getOrPut(page) { Edges(content) }
    }
}

private fun Passage.without(other: Passage): Passage {
    if (places.firstOrNull() != other.places.first()) return this
    val left = other.places.toHashSet()
    val start = places.indexOfFirst { it != null && it !in left }
    return if (start < 0) Passage("", emptyList()) else slice(start..text.lastIndex)
}

/** The outermost lines of a page, where running headers, footers and page numbers stand. */
private class Edges(content: PageContent) {
    private val height = content.height
    private val spoken = content.pieces.filter { it.words > 0 }
    private val rows = rowsOf(spoken)
    private val bodySize = usualSize(spoken)

    /** From line to line. The lower quarter, since a page of few lines is mostly gaps. */
    private val step = rows.zipWithNext { a, b -> b.first().base - a.first().base }.sorted().let { it.getOrNull((it.size - 1) / 4) ?: 0f }
    private val top = rows.take(EDGE_LINES + 1)
    private val bottom = rows.takeLast(EDGE_LINES + 1).asReversed()
    private val shapes = HashMap<Piece, Shape>()

    /** What to leave out, judging by the edges of pages [nearby], each with how many pages away it is. */
    fun margins(nearby: List<Pair<Int, Edges>>): Set<Piece> {
        val found = HashSet<Piece>()
        for (isTop in listOf(true, false)) {
            val lines = if (isTop) top else bottom
            val block = ArrayList<Piece>()
            for (index in 0 until minOf(EDGE_LINES, lines.size)) {
                val inner = lines.getOrNull(index + 1)
                val isApart = inner == null || abs(inner.first().base - lines[index].first().base) > step * APART
                val margins = marginsIn(lines[index], inner, isApart, isTop, nearby)
                block += margins
                val isWholeLine = margins.size == lines[index].size
                // A form repeats more than its header, so more than the outermost line has to stand apart from the rest.
                if (isApart || index == 0 && isWholeLine) found += block
                if (isApart || !isWholeLine) break
            }
        }
        return if (found.size == spoken.size) emptySet() else found
    }

    private fun marginsIn(
        line: List<Piece>,
        inner: List<Piece>?,
        isApart: Boolean,
        isTop: Boolean,
        nearby: List<Pair<Int, Edges>>,
    ): List<Piece> {
        val candidates = line.filter { it.fromEdge(isTop) < height * EDGE_ZONE && it.size <= bodySize * MAX_EDGE_SIZE }
        val repeated = candidates.filter { piece ->
            nearby.any { (distance, page) -> page.repeats(piece, shapeOf(piece), this, isTop, distance) }
        }
        val others = line - repeated.toSet()
        val number = others.singleOrNull { it in candidates && isPageNumber(it.content, isTop) } ?: return repeated
        val standsAlone = others.size == 1 && (isApart || inner?.singleOrNull()?.isNumber != true)
        val isAtEnd = number === line.first() || number === line.last()
        return if (standsAlone || isApart && isAtEnd) repeated + number else repeated
    }

    private fun repeats(piece: Piece, shape: Shape, from: Edges, isTop: Boolean, distance: Int): Boolean =
        (if (isTop) top else bottom).take(EDGE_LINES).any { line ->
            line.any { own ->
                val away = with(from) { piece.fromEdge(isTop) } - own.fromEdge(isTop)
                abs(away) <= piece.size * MAX_SHIFT && shapeOf(own).isSameOn(shape, distance)
            }
        }

    private fun shapeOf(piece: Piece) = shapes.getOrPut(piece) { Shape.of(piece.content) }

    private fun Piece.fromEdge(isTop: Boolean) = if (isTop) middle else height - middle
}

/** A header without its numbers, which may be those of the page. */
private class Shape(private val words: String, private val numbers: List<Int>) {
    /** Numbers that change differ by the pages between, or twice that where two pages are scanned as one. Rows of a table do not. */
    fun isSameOn(other: Shape, distance: Int): Boolean = words == other.words && numbers.size == other.numbers.size &&
        numbers.indices.all { abs(numbers[it] - other.numbers[it]) in listOf(0, distance, 2 * distance) }

    companion object {
        fun of(content: String): Shape {
            val tokens = content.split(' ', '\t', '\u00A0').filter { it.isNotEmpty() }
            val words = StringBuilder()
            val numbers = ArrayList<Int>()
            tokens.forEachIndexed { index, token ->
                val roman = if (index == 0 || index == tokens.lastIndex) romanValue(token) else null
                if (roman != null) {
                    numbers += roman
                    words.append("0 ")
                    return@forEachIndexed
                }
                var isInNumber = false
                for (char in token) {
                    if (!char.isDigit()) {
                        words.append(char)
                    } else if (isInNumber) {
                        numbers[numbers.lastIndex] = numbers.last() * 10 + char.digitToInt()
                    } else {
                        numbers += char.digitToInt()
                        words.append('0')
                    }
                    isInNumber = char.isDigit()
                }
                words.append(' ')
            }
            return Shape(words.toString(), numbers)
        }
    }
}

/** "12", "- 12 -", "Page 3 of 10", "xiv". */
private fun isPageNumber(content: String, isTop: Boolean): Boolean {
    val bare = content.trim { !it.isLetterOrDigit() }
    // At the top a capital numeral is more likely that of a chapter.
    if (romanValue(bare) != null) return !isTop || bare[0].isLowerCase()
    var numbers = 0
    var index = 0
    while (index < content.length) {
        val start = index
        val char = content[index]
        when {
            char.isDigit() -> {
                while (index < content.length && content[index].isDigit()) index++
                if (index - start > MAX_PAGE_DIGITS) return false
                // Not "3.5" or "12-14".
                if (index + 1 < content.length && content[index] in ".,-–:" && content[index + 1].isDigit()) return false
                numbers++
            }
            char.isLetter() -> {
                while (index < content.length && content[index].isLetter()) index++
                if (content.substring(start, index).lowercase() !in PAGE_WORDS) return false
            }
            char.isWhitespace() || char.isISOControl() || char in PAGE_MARKS -> index++
            else -> return false
        }
    }
    return numbers in 1..2
}

private fun romanValue(token: String): Int? {
    if (token.isEmpty() || token.length > MAX_ROMAN) return null
    val capitals = token.uppercase()
    if (token != capitals && token != capitals.lowercase()) return null
    val values = capitals.map { char -> ROMAN_DIGITS.indexOf(char).let { if (it < 0) return null else ROMAN_VALUES[it] } }
    val value = values.indices.sumOf { if (it < values.lastIndex && values[it] < values[it + 1]) -values[it] else values[it] }
    return value.takeIf { it > 0 && toRoman(it) == capitals }
}

private fun toRoman(value: Int): String = buildString {
    var left = value
    for ((step, numeral) in ROMAN_STEPS) {
        while (left >= step) {
            append(numeral)
            left -= step
        }
    }
}

private class Body(val paragraphs: List<Paragraph>, val notes: List<Paragraph>) {
    /** A lone line above a paragraph that begins inside a sentence is a header that no other page has shown to be one. */
    fun firstOfText(): Paragraph? {
        val first = paragraphs.firstOrNull() ?: return null
        return paragraphs.getOrNull(1)?.takeIf { first.lines.size == 1 && !first.startsInside && it.startsInside } ?: first
    }
}

private class Paragraph(val passage: Passage, val lines: List<ReadLine>) {
    /** Begins in the middle of a sentence. */
    val startsInside: Boolean get() = passage.text.firstOrNull { it.isLetterOrDigit() }?.isLowerCase() == true

    /** Whether the sentence at the end runs on to [next], the first paragraph of the next page. */
    fun goesOnIn(next: Paragraph): Boolean {
        val last = lines.last()
        val first = next.lines.first()
        if (last.isTableRow || first.isTableRow || first.marker != Marker.None) return false
        if (passage.text.endsSentence() || isOtherSize(last.line.size, first.line.size, LOOSE_SIZE)) return false
        if (next.startsInside) return true
        // Most scripts have no small letters to tell by, but a sentence that goes on fills its line.
        val letter = next.passage.text.firstOrNull { it.isLetterOrDigit() } ?: return false
        return letter.isLetter() && !letter.isUpperCase() && !last.hasRoomFor(first)
    }
}

private enum class Marker { None, Bullet, Dash, Number }

/**
 * A line and how it stands in its column.
 *
 * @param limit how far the lines around it reach
 */
private class ReadLine(val line: Line, val column: Int, val limit: Float, val isIndented: Boolean, val isTableRow: Boolean) {
    val marker = if (line.isNumberedText) Marker.Number else markerOf(line.content)
    val endsSentence = line.content.endsSentence()
    val endsInHyphen = line.content.trimEnd().let { it.length > 1 && it.last() in HYPHENS && it[it.length - 2].isLetter() }

    /** The next line would have begun on this one if its text belonged here. */
    fun hasRoomFor(next: ReadLine) = limit - line.right > next.line.pieces.first().firstWord + line.size
}

/** @param selected the characters to keep; null for all */
private fun PageContent.toBody(page: Int, selected: IntRange?): Body {
    val bodySize = usualSize(pieces)
    val columns = inReadingOrder(pieces)
    val notes = ArrayList<List<Line>>()
    val texts = columns.mapIndexed { index, lines ->
        val next = columns.getOrNull(index + 1)?.first()
        val start = if (next == null || next.size > bodySize * NOTE_SIZE) notesIn(lines, next, bodySize, height) else lines.size
        if (start < lines.size) notes += lines.subList(start, lines.size)
        lines.subList(0, start)
    }
    val source = LineSource(page, selected)
    return Body(source.paragraphs(texts), source.paragraphs(notes + listOf(beside)))
}

/** Where the footnotes of a column begin. [next] is the first line of the next column. */
private fun notesIn(column: List<Line>, next: Line?, bodySize: Float, height: Float): Int {
    var small = column.size
    while (small > 0 && column[small - 1].size <= bodySize * NOTE_SIZE && column[small - 1].base > height / 2) small--
    if (small == 0) return column.size
    // A notice without a mark shows by the sentence it interrupts.
    if (next?.startsInside == true && !column[small - 1].content.endsSentence()) return small
    while (small < column.size && column[small].content.first().let { !it.isDigit() && it !in NOTE_MARKS }) small++
    return small
}

private class LineSource(private val page: Int, private val selected: IntRange?) {
    fun paragraphs(columns: List<List<Line>>): List<Paragraph> {
        val lines = columns.flatMapIndexed(::placed)
        val steps = lines.zipWithNext { a, b -> if (a.column == b.column) (b.line.base - a.line.base) / a.line.size else 0f }
        val usualStep = median(steps.filter { it > 0f })
        val found = ArrayList<List<ReadLine>>()
        var current = ArrayList<ReadLine>()
        for (line in lines) {
            if (current.isNotEmpty() && startsParagraph(line, current, usualStep)) {
                found += current
                current = ArrayList()
            }
            current += line
        }
        if (current.isNotEmpty()) found += current
        return found.mapNotNull { paragraph ->
            val builder = PassageBuilder()
            paragraph.forEachIndexed { index, line -> builder.add(spoken(line, isFirst = index == 0)) }
            Paragraph(builder.build(), paragraph).takeIf { it.passage.text.any(Char::isLetterOrDigit) }
        }
    }

    /** The characters of a line that are worth speaking. */
    private fun spoken(line: ReadLine, isFirst: Boolean): Passage {
        val text = StringBuilder()
        val places = ArrayList<TextPosition?>()
        for (piece in line.line.cells) {
            if (text.isNotEmpty()) {
                text.append(' ')
                places += null
            }
            piece.chars.forEachIndexed { index, source ->
                if (selected != null && source !in selected) return@forEachIndexed
                val spoken = spokenFor(piece.content[index])
                text.append(spoken)
                if (spoken.isNotEmpty()) TextPosition(page, source).let { place -> repeat(spoken.length) { places += place } }
            }
        }
        blankLeaders(text, places)
        var start = 0
        if (isFirst && line.marker in BULLETS) {
            while (start < text.length && (text[start].isWhitespace() || text[start] in BULLET_MARKS || text[start] in DASH_MARKS)) start++
        }
        val last = text.indexOfLast { !it.isWhitespace() }
        val result = PassageBuilder()
        var isAfterSpace = true
        for (index in start..last) {
            val isSpace = text[index] == ' '
            // Within a line a soft hyphen only marks where the word could have been parted.
            if (isSpace && isAfterSpace || text[index] == SOFT_HYPHEN && index < last) continue
            result.add(text[index], places[index])
            isAfterSpace = isSpace
        }
        return result.build()
    }
}

private fun placed(column: Int, lines: List<Line>): List<ReadLine> = lines.mapIndexed { index, line ->
    val before = lines.getOrNull(index - 1)
    val after = lines.getOrNull(index + 1)
    val nearby = lines.subList(maxOf(index - NEARBY, 0), minOf(index + NEARBY + 1, lines.size))
    ReadLine(
        line = line,
        column = column,
        limit = nearby.filter { it.isInColumnOf(line) && !isOtherSize(it.size, line.size, SAME_SIZE) }.maxOf { it.right },
        isIndented = listOfNotNull(before, after).any { line.left - it.left > line.size * INDENT },
        isTableRow = line.cells.size > 1 && !line.isNumberedText && !line.isJustified(before, after) &&
            (line.widestGap > line.size * CELL_GAP && !line.startsInside || line.isAlignedWith(before) || line.isAlignedWith(after)),
    )
}

private fun Line.isInColumnOf(other: Line): Boolean {
    val shared = minOf(right, other.right) - maxOf(left, other.left)
    return shared >= minOf(right - left, other.right - other.left) / 2
}

/** A number that stands apart from the text it belongs to. */
private val Line.isNumberedText: Boolean
    get() = cells.size == 2 && cells[0].isNumber && cells[0].words == 1 && cells[1].words >= MIN_ITEM_WORDS && !cells[1].isNumber

/**
 * The few words of a line that is spread over the whole width stand as far apart as cells do, but evenly,
 * and the text around them does not keep to the gaps.
 */
private fun Line.isJustified(before: Line?, after: Line?): Boolean {
    val gaps = cells.zipWithNext { a, b -> b.left - a.right }
    val isEven = gaps.max() - gaps.min() < size * UNEVEN
    val isCrossed = cells.zipWithNext { a, b -> (a.right + b.left) / 2 }.any { gap ->
        listOfNotNull(before, after).any { line -> line.cells.any { it.left < gap && it.right > gap } }
    }
    return if (startsInside) isEven || isCrossed else isEven && isCrossed
}

/** Cells begin or end below each other. */
private fun Line.isAlignedWith(other: Line?): Boolean {
    if (other == null || other.cells.size < 2) return false
    val reach = size * ALIGNED
    return other.cells.drop(1).any { below -> cells.drop(1).any { abs(it.left - below.left) < reach } } ||
        minOf(widestGap, other.widestGap) > size * LOOSE_GAP && abs(cells.last().right - other.cells.last().right) < reach
}

private fun startsParagraph(line: ReadLine, paragraph: List<ReadLine>, usualStep: Float): Boolean {
    val before = paragraph.last()
    if (line.isTableRow || before.isTableRow || line.marker == Marker.Bullet) return true
    val hasRoom = before.hasRoomFor(line)
    val startsInside = line.line.startsInside || before.endsInHyphen
    val goesOn = startsInside && !before.endsSentence
    if (line.marker != Marker.None && (hasRoom || before.endsSentence || paragraph.first().marker == line.marker)) return true
    if (isOtherSize(line.line.size, before.line.size, if (goesOn) LOOSE_SIZE else SAME_SIZE)) return true
    if (hasRoom && !startsInside || line.isIndented && (hasRoom || before.endsSentence)) return true
    val step = line.line.base - before.line.base
    val isBelow = step > 0f && minOf(line.line.right, before.line.right) > maxOf(line.line.left, before.line.left)
    if (line.column != before.column && !isBelow) return false
    if (step <= 0f) return !goesOn
    val usual = if (paragraph.size > 1) paragraph[1].line.base - paragraph[0].line.base else usualStep * before.line.size
    if (step > usual * if (goesOn) MAX_STEP_INSIDE else MAX_STEP) return true
    // The first line of the next entry, where all others hang back.
    val indent = line.line.size * INDENT
    return !goesOn && paragraph.size > 1 && before.line.left - line.line.left > indent &&
        abs(line.line.left - paragraph[0].line.left) < indent
}

private fun markerOf(content: String): Marker {
    val text = content.trimStart()
    val first = text.firstOrNull() ?: return Marker.None
    val isApart = text.length == 1 || text[1].isWhitespace()
    return when {
        first in BULLET_MARKS || first in PRIVATE_USE -> Marker.Bullet
        first == '*' && isApart -> Marker.Bullet
        first in DASH_MARKS && isApart -> Marker.Dash
        isNumbered(text) -> Marker.Number
        else -> Marker.None
    }
}

/** "3.", "2.1 Title", "(a)", "b)", "iv." */
private fun isNumbered(text: String): Boolean {
    val token = text.takeWhile { !it.isWhitespace() }
    if (token.length > MAX_NUMBERING || token.length == text.length) return false
    val bare = token.removePrefix("(").removeSuffix(".").removeSuffix(")")
    val isClosed = token == "($bare)" || token == "$bare)" || token == "$bare."
    if (bare.isEmpty() || bare.any { !it.isLetterOrDigit() && it != '.' }) return false
    return when {
        bare.all { it.isDigit() } -> isClosed && bare.length <= MAX_LIST_DIGITS
        bare.all { it.isDigit() || it == '.' } -> bare[0].isDigit() && text.drop(token.length).trimStart().first().isUpperCase()
        token.last() == ')' -> isClosed && (bare.length == 1 || romanValue(bare) != null)
        else -> isClosed && bare.length > 1 && romanValue(bare) != null
    }
}

private fun isOtherSize(a: Float, b: Float, limit: Float) = maxOf(a, b) > minOf(a, b) * limit

/** The size most characters have. */
private fun usualSize(pieces: List<Piece>): Float {
    val sorted = pieces.filter { it.words > 0 }.sortedBy { it.size }
    var left = sorted.sumOf { it.chars.size } / 2
    return sorted.firstOrNull { piece ->
        left -= piece.chars.size
        left < 0
    }?.size ?: 0f
}

private fun spokenFor(char: Char): String = when {
    char.isWhitespace() -> " "
    // The engine puts these where a line ended in a hyphen.
    char == '\u0002' || char == '\uFFFE' -> "-"
    char in LIGATURES -> LIGATURES.getValue(char)
    char == SOFT_HYPHEN || char == '\u200C' || char == '\u200D' -> char.toString()
    char.isISOControl() || char == '\uFFFD' || char in PRIVATE_USE || char.category == CharCategory.FORMAT -> ""
    else -> char.toString()
}

/** The dots between an entry and its page number, and lines to write on. */
private fun blankLeaders(text: StringBuilder, places: MutableList<TextPosition?>) {
    var index = 0
    while (index < text.length) {
        val mark = text[index]
        if (mark !in LEADERS) {
            index++
            continue
        }
        var last = index
        var count = 1
        var next = index + 1
        while (next < text.length && (text[next] == mark || text[next] == ' ')) {
            if (text[next] == mark) {
                last = next
                count++
            }
            next++
        }
        if (count >= MIN_LEADERS) {
            for (blank in index..last) {
                text[blank] = ' '
                places[blank] = null
            }
        }
        index = last + 1
    }
}

/** How many pages to either side can show that a line is a running header: left and right pages often differ. */
private const val REACH = 2

private const val EDGE_LINES = 3
private const val EDGE_ZONE = 0.15f
private const val MAX_EDGE_SIZE = 1.3f
private const val MAX_SHIFT = 1.5f
private const val APART = 1.4f
private const val MAX_PAGE_DIGITS = 4
private const val PAGE_MARKS = "-–—|/.·•()[]~"
private val PAGE_WORDS = (
    "page p pg of seite s von página pág pagina pag de di du sur sivu sida sid side strona str z blz van sayfa trang trg halaman hal " +
        "стр страница из с صفحة صفحه من از पृष्ठ 第 页 頁 ページ 共 쪽 페이지"
    ).split(' ').toHashSet()

// Up to 399, since larger ones do not number pages but spell words such as "mix".
private const val MAX_ROMAN = 9
private const val ROMAN_DIGITS = "IVXLC"
private val ROMAN_VALUES = listOf(1, 5, 10, 50, 100)
private val ROMAN_STEPS = listOf(100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I")

// Shares of the height of the letters.
private const val INDENT = 0.8f
private const val ALIGNED = 0.4f
private const val UNEVEN = 0.8f
private const val LOOSE_GAP = 2f
private const val CELL_GAP = 2.5f

private const val SAME_SIZE = 1.15f
private const val LOOSE_SIZE = 1.3f
private const val NOTE_SIZE = 0.9f
private const val NOTE_MARKS = "*†‡§¹²³⁴⁵⁶⁷⁸⁹"

/** How much further than usual the next line of a paragraph can be, for the sake of a formula or a raised number. */
private const val MAX_STEP = 1.3f
private const val MAX_STEP_INSIDE = 1.9f
private const val NEARBY = 3

private const val MIN_ITEM_WORDS = 3
private const val MAX_NUMBERING = 8
private const val MAX_LIST_DIGITS = 3
private const val BULLET_MARKS = "•◦▪▫‣⁃●○■□◆◇➢➤➔✓✔✗✦★"
private const val DASH_MARKS = "-–—*"
private val BULLETS = setOf(Marker.Bullet, Marker.Dash)
private val PRIVATE_USE = '\uE000'..'\uF8FF'
private const val LEADERS = "._·•-–—=*~"
private const val MIN_LEADERS = 4
private val LIGATURES = mapOf(
    '\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl", '\uFB05' to "st", '\uFB06' to "st",
)
