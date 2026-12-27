package io.github.nikhil914.pdfapp.ocr

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingOrderTest {
    private fun line(left: Float, top: Float, length: Float) = LineBox(left + length / 2, top + 10, length, 20f, 0f)

    private fun check(expected: List<LineBox>) {
        assertEquals(expected, inReadingOrder(expected.reversed()))
        assertEquals(expected, inReadingOrder(expected.sortedBy { it.centerY }))
    }

    private val title = line(100f, 0f, 700f)
    private val left = List(6) { line(0f, 60f + it * 30, 400f) }
    private val right = List(6) { line(460f, 60f + it * 30, 400f) }
    private val table = List(5) { row -> listOf(line(0f, 300f + row * 30, 90f), line(300f, 300f + row * 30, 60f), line(600f, 300f + row * 30, 60f)) }

    @Test
    fun readsColumnsOneAfterTheOther() = check(listOf(title) + left + right)

    @Test
    fun readsTablesAcross() = check(listOf(title) + table.flatten())

    @Test
    fun keepsPartsBelowEachOtherApart() = check(left + right + line(100f, 260f, 700f) + table.flatten())

    @Test
    fun levelsTiltedPages() {
        val angle = 0.04f
        val tilted = (listOf(title) + left + right).map {
            LineBox(it.centerX * cos(angle) - it.centerY * sin(angle), it.centerX * sin(angle) + it.centerY * cos(angle), it.length, it.height, angle)
        }
        assertEquals(tilted, inReadingOrder(tilted.shuffled(kotlin.random.Random(3))))
    }
}
