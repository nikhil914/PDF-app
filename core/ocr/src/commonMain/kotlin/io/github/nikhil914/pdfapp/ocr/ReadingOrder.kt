package io.github.nikhil914.pdfapp.ocr

import kotlin.math.cos
import kotlin.math.sin

/**
 * Sorts lines the way people read them: a gap that runs across the whole block splits it into upper
 * and lower parts, one that runs from top to bottom into columns, and so on inside each part.
 */
internal fun inReadingOrder(lines: List<LineBox>): List<LineBox> {
    if (lines.size < 2) return lines
    // On a tilted page the ends of long lines reach into their neighbours, so the page is levelled first.
    val tilt = lines.map { it.angle }.sorted()[lines.size / 2]
    val along = cos(tilt)
    val across = sin(tilt)
    val levelled = lines.associateBy {
        it.copy(centerX = it.centerX * along + it.centerY * across, centerY = it.centerY * along - it.centerX * across)
    }
    return order(levelled.keys.toList()).map(levelled::getValue)
}

private fun order(lines: List<LineBox>): List<LineBox> {
    if (lines.size < 2) return lines
    val height = lines.map { it.height }.sorted()[lines.size / 2]
    val columns = split(lines, height * COLUMN_GAP, LineBox::left, LineBox::right)
    // Side by side pieces that are short or few are a table or a form, which reads across.
    val isText = columns.all { column -> column.size >= COLUMN_LINES && column.count { it.length > height * COLUMN_WIDTH } * 2 > column.size }
    if (columns.size > 1 && isText) return columns.flatMap(::order)
    val rows = split(lines, height * ROW_GAP, LineBox::top, LineBox::bottom)
    if (rows.size > 1) return joinRows(rows, height).flatMap(::order)
    return inRows(lines)
}

/** Keeps neighbouring rows that share a column gap together, so that columns are not read across. */
private fun joinRows(rows: List<List<LineBox>>, height: Float): List<List<LineBox>> {
    val blocks = ArrayList<List<LineBox>>()
    for (row in rows) {
        val before = blocks.lastOrNull()
        val joined = before.orEmpty() + row
        if (before != null && split(joined, height * COLUMN_GAP, LineBox::left, LineBox::right).size > 1) {
            blocks[blocks.lastIndex] = joined
        } else {
            blocks += row
        }
    }
    // One block again means that no split was gained; its rows are read one by one then.
    return if (blocks.size == 1) rows else blocks
}

private fun split(lines: List<LineBox>, gap: Float, start: (LineBox) -> Float, end: (LineBox) -> Float): List<List<LineBox>> {
    val parts = ArrayList<ArrayList<LineBox>>()
    var reach = 0f
    for (line in lines.sortedBy(start)) {
        if (parts.isEmpty() || start(line) - reach > gap) parts += ArrayList<LineBox>()
        parts.last() += line
        reach = if (parts.last().size == 1) end(line) else maxOf(reach, end(line))
    }
    return parts
}

/** Lines whose middles are level go left to right. */
private fun inRows(lines: List<LineBox>): List<LineBox> {
    val rows = ArrayList<ArrayList<LineBox>>()
    for (line in lines.sortedBy { it.centerY }) {
        val row = rows.lastOrNull()
        if (row != null && line.centerY - row.last().centerY < minOf(line.height, row.last().height) / 2) row += line else rows += arrayListOf(line)
    }
    return rows.flatMap { row -> row.sortedBy { it.left } }
}

private const val COLUMN_GAP = 0.8f
private const val COLUMN_LINES = 4
private const val COLUMN_WIDTH = 8

/** Rows may even overlap a little, because the boxes have a margin. */
private const val ROW_GAP = -0.4f
