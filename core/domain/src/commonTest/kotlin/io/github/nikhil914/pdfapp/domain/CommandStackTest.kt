package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandStackTest {
    private data class Add(val n: Int, val merges: Boolean = false) : Command<Int> {
        override val label = "Add $n"

        override fun apply(state: Int) = state + n

        override fun revert(state: Int) = state - n

        override fun mergeWith(next: Command<Int>): Command<Int>? =
            if (merges && next is Add && next.merges) Add(n + next.n, true) else null
    }

    @Test
    fun undoAndRedoWalkTheHistory() {
        val stack = CommandStack(0).execute(Add(1)).execute(Add(10))
        assertEquals(11, stack.state)
        assertEquals(1, stack.undo().state)
        assertEquals(0, stack.undo().undo().undo().state)
        assertEquals(11, stack.undo().undo().redo().redo().state)
        assertEquals("Add 10", stack.undo().redoLabel)
    }

    @Test
    fun aNewCommandDropsTheRedoHistory() {
        val stack = CommandStack(0).execute(Add(1)).undo().execute(Add(5))
        assertFalse(stack.canRedo)
        assertEquals(5, stack.state)
    }

    @Test
    fun mergedCommandsUndoTogether() {
        val stack = CommandStack(0).execute(Add(1, true)).execute(Add(2, true)).execute(Add(3, true))
        assertEquals(6, stack.state)
        assertEquals(0, stack.undo().state)
    }

    @Test
    fun theLimitKeepsTheNewestCommands() {
        val stack = (1..5).fold(CommandStack(0, limit = 2)) { s, n -> s.execute(Add(n)) }
        assertEquals(15, stack.state)
        val oldest = stack.undo().undo()
        assertEquals(6, oldest.state)
        assertFalse(oldest.canUndo)
        assertTrue(oldest.isModified)
    }

    @Test
    fun modifiedFollowsTheSavePoint() {
        val saved = CommandStack(0).execute(Add(1)).markSaved()
        assertFalse(saved.isModified)
        assertTrue(saved.execute(Add(2)).isModified)
        assertFalse(saved.execute(Add(2)).undo().isModified)
        assertTrue(saved.undo().isModified)
        assertFalse(saved.undo().redo().isModified)
    }

    @Test
    fun aSavePointInADroppedRedoHistoryCannotBeReachedAgain() {
        val stack = CommandStack(0).execute(Add(1)).markSaved().undo().execute(Add(1))
        assertTrue(stack.isModified)
        assertTrue(stack.undo().isModified)
    }

    @Test
    fun aCommandDoesNotMergeIntoTheSavedOne() {
        val stack = CommandStack(0).execute(Add(1, true)).markSaved().execute(Add(2, true))
        assertTrue(stack.isModified)
        assertEquals(1, stack.undo().state)
    }
}
