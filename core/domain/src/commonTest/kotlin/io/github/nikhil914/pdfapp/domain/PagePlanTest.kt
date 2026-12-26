package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PagePlanTest {
    private val a4 = PdfPageSize(595f, 842f)
    private val plan = PagePlan.of(List(5) { a4 })

    private fun PagePlan.order() = pages.map { (it.origin as? PageOrigin.FromFile)?.index }

    private fun ids(vararg positions: Int) = positions.map { plan.pages[it].id }.toSet()

    @Test
    fun movesPagesTogetherAndKeepsTheirOrder() {
        assertEquals(listOf(1, 3, 0, 2, 4), plan.move(ids(3, 1), 0).order())
        assertEquals(listOf(0, 2, 4, 1, 3), plan.move(ids(1, 3), 5).order())
        assertEquals(listOf(0, 1, 2, 3, 4), plan.move(ids(1, 2), 2).order())
    }

    @Test
    fun agreesWithPageMap() {
        val map = PageMap.identity(5)
        for (target in 0..5) {
            assertEquals(map.move(setOf(1, 4), target), plan.move(ids(1, 4), target).toPageMap())
        }
        assertEquals(map.delete(setOf(0, 2)), plan.delete(ids(0, 2)).toPageMap())
    }

    @Test
    fun followsAPageThroughDeletingAndInserting() {
        val changed = plan.delete(ids(0)).insert(1, listOf(NewPage(PageOrigin.Blank(PagePattern.Lined), a4))).toPageMap()
        assertNull(changed.currentIndexOf(0))
        assertEquals(0, changed.currentIndexOf(1))
        assertEquals(2, changed.currentIndexOf(2))
        assertNull(changed.originalIndexAt(1))
    }

    @Test
    fun givesEveryCopyItsOwnId() {
        val twice = plan.duplicate(ids(0, 1)).let { it.duplicate(setOf(it.pages[0].id)) }
        assertEquals(listOf(0, 0, 0, 1, 1, 2, 3, 4), twice.order())
        assertEquals(twice.size, twice.pages.map { it.id }.toSet().size)
    }

    @Test
    fun turnsAddUpAndSwapTheSize() {
        val turned = plan.rotate(ids(0), 1).rotate(ids(0), -2)
        assertEquals(3, turned.pages[0].quarterTurns)
        assertEquals(PdfPageSize(842f, 595f), turned.pages[0].displaySize)
        assertEquals(a4, turned.pages[1].displaySize)
    }

    @Test
    fun cropsTheEdgeThatIsSeen() {
        val cropped = plan.rotate(ids(0), 1).crop(ids(0), PageMargins(left = 100f)).pages[0]
        // Turned clockwise, the bottom of the page is on the left.
        assertEquals(PageMargins(bottom = 100f), cropped.crop)
        assertEquals(PdfPageSize(742f, 595f), cropped.displaySize)
        val margins = PageMargins(1f, 2f, 3f, 4f)
        for (turns in 0..3) assertEquals(margins, margins.turned(turns).turned(-turns))
    }

    @Test
    fun ignoresACropThatLeavesNothing() {
        assertEquals(plan, plan.crop(ids(0), PageMargins(left = 300f, right = 290f)))
    }

    @Test
    fun undoReturnsToTheSamePlan() {
        val deleted = plan.delete(ids(2))
        val stack = CommandStack(plan).execute(PlanChange("Delete", plan, deleted))
        assertEquals(deleted, stack.state)
        assertEquals(plan, stack.undo().state)
        assertEquals(deleted, stack.undo().redo().state)
    }
}
