package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.ViewRect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Characters of one line without a wide gap between them. Coordinates follow the reading direction: left is
 * where a line begins, also for right to left scripts and text that stands sideways, and top is the first line.
 *
 * @param chars places in [text], in the order they are read, never empty
 * @param base where the letters stand
 * @param size the height of a capital letter, measured so that a line without capitals gives the same
 * @param firstWord how wide the first word is
 */
internal class Piece(
    text: String,
    val chars: IntArray,
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val base: Float,
    val size: Float,
    val firstWord: Float,
) {
    val content: String = buildString(chars.size) { for (index in chars) append(text[index]) }
    val middle: Float get() = (top + bottom) / 2

    /** Where it comes in the text of the page. */
    val order: Int = chars.min()
    val words: Int = countWords(content)
    val lowercase: Boolean = content.firstOrNull { it.isLetterOrDigit() }?.isLowerCase() == true
    val isNumber: Boolean = words > 0 && content.count { it.isDigit() } > content.count { it.isLetter() }
}

/** What stands side by side on one line, such as the cells of a table. */
internal class Line(val pieces: List<Piece>) {
    /** The spoken pieces; a bullet can stand apart from its text. */
    val cells: List<Piece> = pieces.filter { it.words > 0 }
    private val widest = cells.ifEmpty { pieces }.maxBy { it.right - it.left }

    val left: Float = pieces.minOf { it.left }
    val right: Float = pieces.maxOf { it.right }
    val base: Float = widest.base
    val size: Float = widest.size
    val content: String = pieces.joinToString(" ") { it.content.trim() }
    val startsInside: Boolean = cells.firstOrNull()?.lowercase == true
    val widestGap: Float = cells.zipWithNext { a, b -> b.left - a.right }.maxOrNull() ?: 0f
}

/**
 * @param height of the page along [Piece.top]
 * @param beside text that stands at an angle to the rest, already in lines
 */
internal class PageContent(val pieces: List<Piece>, val height: Float, val beside: List<Line>)

/**
 * Takes the page apart into pieces. Small text at another angle, such as a stamp along the margin or a
 * watermark, would only interrupt the reading, so it is left out unless [everything] is asked for.
 */
internal fun contentOf(page: SpeechPage, everything: Boolean = false): PageContent {
    val text = page.text.text
    val boxes = boxesInView(page)
    val turns = turnsOf(text, boxes)
    val letters = IntArray(Turn.entries.size)
    text.forEachIndexed { index, char -> if (char.isLetterOrDigit()) letters[turns[index].ordinal]++ }
    val main = Turn.entries.maxBy { letters[it.ordinal] }
    val size = page.geometry.displaySize
    val rightToLeft = readsRightToLeft(text)

    fun piecesOf(turn: Turn): List<Piece> {
        val along = if (turn.sideways) size.height else size.width
        val across = if (turn.sideways) size.width else size.height
        val placed = Array(text.length) { index ->
            boxes[index]?.takeIf { turns[index] == turn }?.turned(turn, along, across, rightToLeft)
        }
        return PieceBuilder(text, placed, rightToLeft).build()
    }

    val beside = Turn.entries
        .filter { it != main && letters[it.ordinal] > 0 }
        .filter { everything || it != Turn.Slanted && letters[it.ordinal] >= letters[main.ordinal] * BESIDE_SHARE }
        .flatMap { turn -> inReadingOrder(piecesOf(turn)).flatten() }
    return PageContent(piecesOf(main), if (main.sideways) size.width else size.height, beside)
}

private enum class Turn(val sideways: Boolean) { Upright(false), Down(true), Up(true), Slanted(false) }

private fun ViewRect.turned(turn: Turn, along: Float, across: Float, mirrored: Boolean): ViewRect {
    val box = when (turn) {
        Turn.Upright, Turn.Slanted -> this
        Turn.Down -> ViewRect(top, across - right, bottom, across - left)
        Turn.Up -> ViewRect(along - bottom, left, along - top, right)
    }
    return if (mirrored) box.copy(left = along - box.right, right = along - box.left) else box
}

/** The box of each visible character. One without a box takes that of its neighbour on the line. */
private fun boxesInView(page: SpeechPage): Array<ViewRect?> {
    val mapper = CoordinateMapper(page.geometry, 1f)
    val text = page.text.text
    val boxes = Array(text.length) { index ->
        val box = page.text.box(index)?.takeIf { !text[index].isGap() && (it.width > 0f || it.height > 0f) }
        box?.let(mapper::toView)
    }
    var below = 0f
    forEachLine(text) { line ->
        val known = line.firstNotNullOfOrNull { boxes[it] }
        var last = known
        for (index in line) {
            if (text[index].isGap()) continue
            if (known == null) {
                val x = (index - line.first) * GUESSED_WIDTH
                boxes[index] = ViewRect(x, below + GUESSED_GAP, x + GUESSED_WIDTH, below + GUESSED_GAP + GUESSED_HEIGHT)
            } else {
                boxes[index] = boxes[index] ?: last
            }
            last = boxes[index]
        }
        last?.let { below = it.bottom }
    }
    return boxes
}

private inline fun forEachLine(text: String, action: (IntRange) -> Unit) {
    var start = 0
    for (index in 0..text.length) {
        if (index < text.length && text[index] != '\n' && text[index] != '\r') continue
        if (index > start) action(start until index)
        start = index + 1
    }
}

private fun turnsOf(text: String, boxes: Array<ViewRect?>): Array<Turn> {
    val turns = Array(text.length) { Turn.Upright }
    forEachLine(text) { line ->
        val known = arrayOfNulls<Turn>(line.last - line.first + 1)
        var start = line.first
        while (start <= line.last) {
            var end = start
            while (end <= line.last && boxes[end] != null) end++
            if (end - start >= MIN_TURN_LETTERS) known.fill(turnOf(boxes[start]!!, boxes[end - 1]!!), start - line.first, end - line.first)
            start = end + 1
        }
        val other = known.firstNotNullOfOrNull { it } ?: Turn.Upright
        for (index in line) turns[index] = known[index - line.first] ?: other
    }
    return turns
}

/** Letters differ in height, so half a letter up or down says nothing about a short word. */
private fun turnOf(first: ViewRect, last: ViewRect): Turn {
    val across = abs(first.left + first.right - last.left - last.right) / 2
    val down = (last.top + last.bottom - first.top - first.bottom) / 2
    return when {
        abs(down) - maxOf(first.height, last.height) / 2 <= across * MAX_SLOPE -> Turn.Upright
        across - maxOf(first.width, last.width) / 2 > abs(down) * MAX_SLOPE -> Turn.Slanted
        down > 0 -> Turn.Down
        else -> Turn.Up
    }
}

private enum class Kind { RightToLeft, LeftToRight, Number, Mark }

private fun kindOf(char: Char) = when {
    char.isDigit() -> Kind.Number
    char.isRightToLeft() -> Kind.RightToLeft
    char.isLetter() -> Kind.LeftToRight
    else -> Kind.Mark
}

/** Characters of one direction without a space between them. [space] follows them in the text. */
private class Run(val kind: Kind, first: Int, val order: Int) {
    val chars = arrayListOf(first)
    var space: Int? = null
}

private class PieceBuilder(private val text: String, private val boxes: Array<ViewRect?>, private val rightToLeft: Boolean) {
    private val isLetter = BooleanArray(text.length) { boxes[it] != null && text[it].isLetterOrDigit() }
    private val isLow = BooleanArray(text.length) { isLetter[it] && text[it] in LOW_LETTERS }
    private val tall = medianOf(text.indices) { index -> boxes[index]?.takeIf { isLetter[index] && !isLow[index] }?.height }
    private val low = medianOf(text.indices) { index -> boxes[index]?.takeIf { isLow[index] }?.height }

    /** Some engines give every letter the height of the font, others that of its shape. */
    private val lowShare = if (tall > 0f && low > 0f) (low / tall).coerceIn(MIN_LOW_SHARE, 1f) else 1f
    private val usual = maxOf(tall, low)

    private val pieces = ArrayList<Piece>()
    private val line = ArrayList<Int>()
    private var top = 0f
    private var bottom = 0f
    private var last: ViewRect? = null

    fun build(): List<Piece> {
        for (index in text.indices) {
            val char = text[index]
            val box = boxes[index]
            when {
                box != null -> {
                    if (!isOnLine(box)) finishLine()
                    top = if (last == null) box.top else minOf(top, box.top)
                    bottom = if (last == null) box.bottom else maxOf(bottom, box.bottom)
                    last = box
                    line += index
                }
                char == '\n' || char == '\r' -> if (!isDropCap()) finishLine()
                !char.isGap() -> finishLine()
                line.isNotEmpty() -> line += index
            }
        }
        finishLine()
        return pieces
    }

    private fun isOnLine(box: ViewRect): Boolean {
        val before = last ?: return true
        val middle = (box.top + box.bottom) / 2
        val away = maxOf(top - middle, middle - bottom, 0f)
        val height = maxOf(bottom - top, box.height, usual)
        val next = maxOf(box.left - before.right, before.left - box.right) < height / 2
        return away <= height * if (next) NEAR_DRIFT else FAR_DRIFT
    }

    /** A capital over several lines stands on the last of them, but belongs to the word on the first. */
    private fun isDropCap() = line.size == 1 && text[line[0]].isUpperCase() && bottom - top > usual * MIN_DROP_CAP

    private fun finishLine() {
        if (last != null) splitAtGaps(line.toIntArray().let { if (rightToLeft) inReadingOrder(it) else it })
        line.clear()
        last = null
    }

    /** By position and not in the order of the text, since a line can hold words of both directions. */
    private fun splitAtGaps(drawn: IntArray) {
        val size = sizeOf(drawn)
        val chars = withoutNoteNumbers(drawn, baseOf(drawn), size)
        val sorted = chars.filter { boxes[it] != null }.sortedBy { boxes[it]!!.left }
        if (sorted.isEmpty()) return
        val starts = ArrayList<Float>()
        val gaps = ArrayList<Float>()
        var reach = Float.MAX_VALUE
        for (index in sorted) {
            val box = boxes[index]!!
            if (box.left > reach) {
                starts += box.left
                gaps += box.left - reach
            }
            reach = if (reach == Float.MAX_VALUE) box.right else maxOf(reach, box.right)
        }
        val spaces = gaps.filter { it > size * MIN_SPACE }
        val stretched = if (spaces.size >= MIN_SPACES) median(spaces) * STRETCH else 0f
        val wide = stretched.coerceIn(size * MIN_WIDE_GAP, size * MAX_WIDE_GAP)
        val cuts = starts.filterIndexed { index, _ -> gaps[index] > wide }
        if (cuts.isEmpty()) {
            pieces += piece(chars, size)
            return
        }
        val parts = List(cuts.size + 1) { ArrayList<Int>() }
        var part = 0
        for (index in chars) {
            boxes[index]?.let { box -> part = cuts.binarySearch(box.left).let { if (it >= 0) it + 1 else -it - 1 } }
            if (boxes[index] != null || parts[part].isNotEmpty()) parts[part] += index
        }
        for (indices in parts) if (indices.isNotEmpty()) indices.toIntArray().let { pieces += piece(it, sizeOf(it)) }
    }

    private fun piece(chars: IntArray, size: Float): Piece {
        val shapes = chars.asList().mapNotNull { boxes[it] }
        var wordStart = Float.MAX_VALUE
        var wordEnd = -Float.MAX_VALUE
        for (index in chars) {
            val box = boxes[index] ?: break
            wordStart = minOf(wordStart, box.left)
            wordEnd = maxOf(wordEnd, box.right)
            if (text[index].isUnspaced()) break
        }
        return Piece(
            text = text,
            chars = chars,
            left = shapes.minOf { it.left },
            right = shapes.maxOf { it.right },
            top = shapes.minOf { it.top },
            bottom = shapes.maxOf { it.bottom },
            base = baseOf(chars),
            size = size,
            firstWord = wordEnd - wordStart,
        )
    }

    /**
     * A line that runs from right to left often comes as it is drawn, from its left end, with at most the letters of
     * each word turned round. Words of the other direction in between keep their order.
     */
    private fun inReadingOrder(chars: IntArray): IntArray {
        val runs = ArrayList<Run>()
        for (index in chars) {
            val kind = kindOf(text[index])
            val run = runs.lastOrNull()
            when {
                boxes[index] == null -> run?.space = index
                run != null && run.space == null && kind != Kind.Mark && run.kind == kind -> run.chars += index
                else -> runs += Run(kind, index, order = runs.size)
            }
        }
        for (run in runs) {
            val isDrawnOrder = run.kind == Kind.RightToLeft && boxes[run.chars.first()]!!.left > boxes[run.chars.last()]!!.left
            if (isDrawnOrder) run.chars.reverse()
        }
        val middles = runs.associateWith { run -> run.chars.sumOf { (boxes[it]!!.left + boxes[it]!!.right).toDouble() } / run.chars.size }
        runs.sortBy { middles.getValue(it) }
        var from = 0
        while (from < runs.size) {
            var to = from
            if (runs[from].kind == Kind.LeftToRight) {
                for (index in from until runs.size) {
                    if (runs[index].kind == Kind.RightToLeft) break
                    if (runs[index].kind == Kind.LeftToRight) to = index
                }
                runs.subList(from, to + 1).reverse()
            }
            from = to + 1
        }
        val result = ArrayList<Int>(chars.size)
        runs.forEachIndexed { index, run ->
            result += run.chars
            val next = runs.getOrNull(index + 1) ?: return@forEachIndexed
            when (next.order - run.order) {
                1 -> run.space
                -1 -> next.space
                else -> run.space ?: next.space
            }?.let(result::add)
        }
        return result.toIntArray()
    }

    /** The raised number behind a word that points to a footnote would be read as part of the text. */
    private fun withoutNoteNumbers(chars: IntArray, base: Float, size: Float): IntArray {
        var letters = 0
        var isInWord = false
        var isAfterMark = false
        return chars.filter { index ->
            val char = text[index]
            val box = boxes[index]
            val isRaised = char.isDigit() && box != null && base - box.bottom > size * RAISED && box.height < size
            if (char.isLetter()) letters = if (isInWord) letters + 1 else 1
            if (char.isDigit() && !isRaised) {
                letters = 0
                isAfterMark = false
            }
            isInWord = !char.isWhitespace()
            if (!char.isDigit()) isAfterMark = char in NOTED_MARKS
            !isRaised || !isAfterMark && letters < MIN_NOTED_WORD
        }.toIntArray()
    }

    private fun baseOf(chars: IntArray): Float {
        val base = medianOf(chars.asList()) { index -> boxes[index]?.takeIf { isLetter[index] }?.bottom }
        return if (base > 0f) base else chars.maxOf { boxes[it]?.bottom ?: 0f }
    }

    private fun sizeOf(chars: IntArray): Float {
        val size = medianOf(chars.asList()) { index ->
            boxes[index]?.takeIf { isLetter[index] }?.let { if (isLow[index]) it.height / lowShare else it.height }
        }
        return if (size > 0f) size else usual.takeIf { it > 0f } ?: chars.maxOf { boxes[it]?.height ?: 0f }
    }
}

/** The lines of each column, one column after the other. Text over the whole width is a column of its own. */
internal fun inReadingOrder(pieces: List<Piece>): List<List<Line>> {
    val columns = ArrayList<List<Line>>()
    fun read(part: List<Piece>, depth: Int) {
        val bands = if (depth < MAX_DEPTH) columnsOf(part) else null
        when {
            part.isEmpty() -> return
            bands == null -> columns += linesOf(part)
            else -> for (band in bands) {
                if (band.isSplit) {
                    read(band.left, depth + 1)
                    read(band.right, depth + 1)
                } else {
                    read(band.pieces, depth + 1)
                }
            }
        }
    }
    read(pieces, 0)
    return columns
}

/** A stretch of the page from top to bottom, with what stands on either side of a gutter. */
private class Band(val pieces: List<Piece>, val left: List<Piece>, val right: List<Piece>, val isSplit: Boolean)

/** Null when there is no gutter with running text on both sides. */
private fun columnsOf(pieces: List<Piece>): List<Band>? =
    guttersOf(pieces).firstNotNullOfOrNull { gutter -> bandsAt(gutter, pieces) }

/** Places few pieces reach across, the most promising first. */
private fun guttersOf(pieces: List<Piece>): List<Float> {
    val spoken = pieces.filter { it.words > 0 }
    if (spoken.size < 2 * MIN_COLUMN_LINES) return emptyList()
    val start = spoken.minOf { it.left }
    val step = (spoken.maxOf { it.right } - start) / STEPS
    if (step <= 0f) return emptyList()
    val ending = IntArray(STEPS + 1)
    val starting = IntArray(STEPS + 1)
    for (piece in spoken) {
        ending[ceil((piece.innerRight - start) / step).toInt().coerceIn(0, STEPS)]++
        starting[floor((piece.innerLeft - start) / step).toInt().coerceIn(0, STEPS)]++
    }
    val fewer = IntArray(STEPS + 1)
    val across = IntArray(STEPS + 1)
    var left = 0
    var right = spoken.size
    for (index in 0..STEPS) {
        left += ending[index]
        fewer[index] = minOf(left, right)
        across[index] = spoken.size - left - right
        right -= starting[index]
    }
    val found = ArrayList<Pair<Float, Float>>()
    var from = 0
    while (from <= STEPS) {
        var to = from
        while (to < STEPS && across[to + 1] == across[from] && fewer[to + 1] == fewer[from]) to++
        val isLow = (from == 0 || across[from - 1] >= across[from]) && (to == STEPS || across[to + 1] >= across[from])
        if (isLow && fewer[from] >= 2) found += (start + (from + to) / 2f * step) to fewer[from] - across[from] / 4f
        from = to + 1
    }
    return found.sortedByDescending { it.second }.take(MAX_GUTTERS).map { it.first }
}

// Slanted letters and hanging punctuation reach into the gutter a little.
private val Piece.innerLeft get() = minOf(left + size * OVERHANG, (left + right) / 2)
private val Piece.innerRight get() = maxOf(right - size * OVERHANG, (left + right) / 2)

/** What reaches across the [gutter], such as a heading, parts the page into bands. */
private fun bandsAt(gutter: Float, pieces: List<Piece>): List<Band>? {
    val sorted = pieces.sortedBy { it.middle }
    val across = sorted.filter { it.innerLeft < gutter && it.innerRight > gutter }
    val runs = ArrayList<Pair<Boolean, ArrayList<Piece>>>()
    var next = 0
    for (piece in sorted) {
        while (next < across.size && across[next].bottom < piece.middle) next++
        val isSpanned = next < across.size && across[next].top <= piece.middle
        if (runs.lastOrNull()?.first != isSpanned) runs += isSpanned to ArrayList()
        runs.last().second += piece
    }
    fun bands(minLines: Int) = runs.map { (isSpanned, run) ->
        val (left, right) = run.partition { it.innerRight <= gutter }
        Band(run, left, right, isSplit = !isSpanned && areColumns(left, right, minLines))
    }
    if (bands(MIN_COLUMN_LINES).none { it.isSplit }) return null
    // Where the page has shown to have columns, a line or two beside each other are enough.
    val merged = ArrayList<Band>()
    for (band in bands(1)) {
        val last = merged.lastOrNull()
        if (last != null && !last.isSplit && !band.isSplit) {
            merged[merged.lastIndex] = Band(last.pieces + band.pieces, emptyList(), emptyList(), isSplit = false)
        } else {
            merged += band
        }
    }
    return merged
}

private fun areColumns(left: List<Piece>, right: List<Piece>, minLines: Int): Boolean {
    if (left.isEmpty() || right.isEmpty()) return false
    val overlap = minOf(left.maxOf { it.bottom }, right.maxOf { it.bottom }) - maxOf(left.minOf { it.top }, right.minOf { it.top })
    val shorter = minOf(left.heightInAll(), right.heightInAll())
    if (overlap < shorter * MIN_OVERLAP) return false
    val leftSide = Side(left)
    val rightSide = Side(right)
    return leftSide.isRunningText(minLines) && rightSide.isRunningText(minLines) && !areRows(leftSide, rightSide)
}

private fun List<Piece>.heightInAll() = maxOf { it.bottom } - minOf { it.top }

private class Side(val pieces: List<Piece>) {
    val rows = rowsOf(pieces)
    private val words = pieces.sumOf { it.words }.toFloat() / rows.size
    private val fill = rows.map { row -> row.maxOf { it.right } - row.minOf { it.left } }.average() /
        (pieces.maxOf { it.right } - pieces.minOf { it.left })

    fun isRunningText(minLines: Int) = rows.size >= minLines && words >= MIN_WORDS && fill >= MIN_FILL

    /** Cells hold phrases that begin afresh, while a line of running text mostly begins inside a sentence. */
    fun isSurelyRunningText(): Boolean {
        val cased = pieces.filter { piece -> piece.content.any { it.isLowerCase() } }
        val isCased = cased.size * 2 > pieces.size
        return words >= MIN_SURE_WORDS && fill >= MIN_SURE_FILL && (!isCased || cased.count { it.lowercase } >= cased.size * MIN_LOWERCASE)
    }
}

/** Whether the text goes from the left side back to the right one row after the other, as the cells of a table do. */
private fun areRows(left: Side, right: Side): Boolean {
    val sides = (left.pieces.map { it to true } + right.pieces.map { it to false }).sortedBy { it.first.order }
    var returns = 0
    var bottom = sides.first().first.bottom
    for (index in 1..sides.lastIndex) {
        val (piece, isLeft) = sides[index]
        if (isLeft && !sides[index - 1].second) {
            if (piece.middle < bottom) return false
            returns++
        }
        bottom = maxOf(bottom, piece.bottom)
    }
    if (returns == 0) return false
    val isLineByLine = returns + 1 >= minOf(left.rows.size, right.rows.size) * LINE_BY_LINE
    return !isLineByLine || !left.isSurelyRunningText() || !right.isSurelyRunningText()
}

/** What stands on the same line, from top to bottom. */
internal fun rowsOf(pieces: List<Piece>): List<List<Piece>> {
    val rows = ArrayList<ArrayList<Piece>>()
    for (piece in pieces.sortedBy { it.base }) {
        val row = rows.lastOrNull()
        if (row != null && piece.base - row.first().base <= maxOf(piece.size, row.first().size) * SAME_LINE) {
            row += piece
        } else {
            rows += arrayListOf(piece)
        }
    }
    for (row in rows) row.sortBy { it.left }
    return rows
}

/**
 * Line by line from the top. Only where the text itself goes back up to stand beside what came before, as
 * with cells of several lines, its own order is kept.
 */
private fun linesOf(pieces: List<Piece>): List<Line> {
    val rows = rowsOf(pieces)
    val rowOf = HashMap<Piece, Int>()
    rows.forEachIndexed { index, row -> row.forEach { rowOf[it] = index } }
    // For each row the last one it is entangled with.
    val until = IntArray(rows.size) { it }
    for ((before, after) in pieces.sortedBy { it.order }.zipWithNext()) {
        val from = rowOf.getValue(after)
        val to = rowOf.getValue(before)
        if (from < to && (after.left >= before.right || after.right <= before.left)) until[from] = maxOf(until[from], to)
    }
    val lines = ArrayList<Line>()
    var first = 0
    while (first < rows.size) {
        var last = until[first]
        var index = first
        while (index <= last) last = maxOf(last, until[index++])
        val block = rows.subList(first, last + 1)
        if (block.size == 1 || isTableByColumns(block)) block.mapTo(lines, ::Line) else lines += inOwnOrder(block.flatten(), rowOf)
        first = last + 1
    }
    return lines
}

private fun isTableByColumns(rows: List<List<Piece>>): Boolean {
    val cells = rows.flatten().filter { it.words > 0 }
    if (cells.count { it.isNumber } * 3 > cells.size) return true
    return rows.any { it.size > 2 } && cells.sumOf { it.words } < cells.size * MIN_WORDS && cells.count { it.lowercase } * 5 < cells.size
}

private fun inOwnOrder(pieces: List<Piece>, rowOf: Map<Piece, Int>): List<Line> {
    val lines = ArrayList<ArrayList<Piece>>()
    for (piece in pieces.sortedBy { it.order }) {
        val before = lines.lastOrNull()?.last()
        val isBeside = before != null && rowOf[before] == rowOf[piece] && piece.left >= before.right
        if (isBeside) lines.last() += piece else lines += arrayListOf(piece)
    }
    return lines.map(::Line)
}

/** The middle one, the lower of two; 0 when there is none. */
internal fun median(values: List<Float>): Float = medianOf(values) { it }

private inline fun <T> medianOf(items: Iterable<T>, value: (T) -> Float?): Float {
    val values = FloatArray(items.count())
    var count = 0
    for (item in items) value(item)?.let { values[count++] = it }
    if (count == 0) return 0f
    values.sort(0, count)
    return values[(count - 1) / 2]
}

private fun countWords(content: String): Int {
    var words = 0
    var unspaced = 0
    var isInWord = false
    for (char in content) {
        if (char.isUnspaced()) unspaced++
        val isLetter = (char.isLetterOrDigit() || char == '&') && !char.isUnspaced()
        if (isLetter && !isInWord) words++
        isInWord = isLetter || isInWord && !char.isWhitespace()
    }
    return words + (unspaced + UNSPACED_WORD - 1) / UNSPACED_WORD
}

private fun readsRightToLeft(text: String): Boolean {
    val letters = text.count { it.isLetter() }
    return letters > 0 && text.count { it.isRightToLeft() } * 2 > letters
}

/** White space or a control character: nothing to see on the page. */
private fun Char.isGap() = isWhitespace() || isISOControl() || this == '\uFFFE'

private fun Char.isRightToLeft() = this in '\u0590'..'\u08FF' || this in '\uFB1D'..'\uFDFF' || this in '\uFE70'..'\uFEFC'

/** Letters of scripts that put no spaces between words. */
internal fun Char.isUnspaced() = this in '\u0E00'..'\u0EFF' || this in '\u1000'..'\u109F' || this in '\u1780'..'\u17FF' ||
    this in '\u3001'..'\u30FF' || this in '\u3400'..'\u9FFF' || this in '\uF900'..'\uFAFF' || this in '\uFF01'..'\uFF60' ||
    this in '\uD840'..'\uD87F'

/** Letters without a stem up or down. */
private val LOW_LETTERS = "acemnorsuvwxzавгежзиклмнопстхчшъыьэюяαεικνοπστυω".toHashSet()

private const val BESIDE_SHARE = 0.15f
private const val MIN_TURN_LETTERS = 3

/** Up to about 20 degrees counts as straight, as a page scanned askew is. */
private const val MAX_SLOPE = 0.36f

private const val GUESSED_WIDTH = 6f
private const val GUESSED_HEIGHT = 10f
private const val GUESSED_GAP = 4f

// Shares of the height of the letters. Boxes can be as low as a full stop or as high as the font.
private const val MIN_LOW_SHARE = 0.4f
private const val NEAR_DRIFT = 0.8f
private const val FAR_DRIFT = 0.5f
private const val SAME_LINE = 0.5f
private const val OVERHANG = 0.3f
private const val RAISED = 0.2f
private const val MIN_DROP_CAP = 1.8f
private const val NOTED_MARKS = ".,;:!?)”\""
private const val MIN_SPACE = 0.12f
private const val MIN_WIDE_GAP = 1.2f
private const val MAX_WIDE_GAP = 1.6f

/** A justified line has wide spaces everywhere, so a gap has to stand out among them unless it is wide enough for a gutter. */
private const val STRETCH = 1.6f
private const val MIN_SPACES = 3

private const val MAX_DEPTH = 12
private const val STEPS = 400
private const val MAX_GUTTERS = 8
private const val MIN_COLUMN_LINES = 3
private const val MIN_OVERLAP = 0.3f

/** Averages per line of a column. */
private const val MIN_WORDS = 2.6f
private const val MIN_SURE_WORDS = 4f
private const val MIN_FILL = 0.5
private const val MIN_SURE_FILL = 0.7
private const val MIN_LOWERCASE = 0.2f
private const val LINE_BY_LINE = 0.7f
private const val UNSPACED_WORD = 3
