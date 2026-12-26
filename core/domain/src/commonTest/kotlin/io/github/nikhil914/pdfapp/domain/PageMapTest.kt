package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PageMapTest {
    private fun PageMap.order() = slots.map { (it as? PageMap.Slot.Original)?.index }

    private val five = PageMap.identity(5)

    @Test
    fun movesForwardAndBackward() {
        assertEquals(listOf<Int?>(1, 2, 0, 3, 4), five.move(setOf(0), 3).order())
        assertEquals(listOf<Int?>(3, 0, 1, 2, 4), five.move(setOf(3), 0).order())
        assertEquals(listOf<Int?>(1, 3, 0, 2, 4), five.move(setOf(0, 2), 4).order())
        assertEquals(five, five.move(setOf(2), 2))
    }

    @Test
    fun deletedPagesHaveNoPosition() {
        val map = five.delete(setOf(1, 3))
        assertEquals(listOf<Int?>(0, 2, 4), map.order())
        assertNull(map.currentIndexOf(1))
        assertEquals(1, map.currentIndexOf(2))
        assertEquals(4, map.originalIndexAt(2))
    }

    @Test
    fun insertedAndDuplicatedPagesShiftTheRest() {
        val map = five.insert(1, PageMap.Slot.Inserted(7)).duplicate(0)
        assertEquals(listOf(0, 0, null, 1, 2, 3, 4), map.order())
        assertEquals(3, map.currentIndexOf(1))
        assertNull(map.originalIndexAt(2))
    }

    @Test
    fun positionsSurviveAChainOfEdits() {
        val map = five.move(setOf(4), 0).delete(setOf(1)).insert(2, PageMap.Slot.Inserted(1))
        assertEquals(listOf(4, 1, null, 2, 3), map.order())
        assertEquals(0, map.currentIndexOf(4))
        assertEquals(4, map.currentIndexOf(3))
    }
}
