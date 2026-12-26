package io.github.nikhil914.pdfapp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FormsTest {
    private fun field(kind: FieldKind = FieldKind.Text, change: FormField.() -> FormField = { this }) =
        FormField("field", "Field", kind, emptyList()).change()

    private fun FormField.problem(vararg values: String) = problemWith(values.toList())

    @Test
    fun datesFollowTheirPattern() {
        val cases = mapOf(
            "dd/mm/yyyy" to "09/02/2024", "d.m.yy" to "9.2.24", "mmm d, yyyy" to "Feb 9, 2024", "yyyy-mm-dd" to "2024-02-09",
            "mmmm d yyyy" to "February 9 2024",
        )
        for ((pattern, text) in cases) {
            val date = CalendarDate(2024, 2, 9)
            val parsed = assertNotNull(DatePattern.of(pattern), pattern)
            assertEquals(text, parsed.format(date))
            assertEquals(date, parsed.parse(text), pattern)
        }
        val pattern = DatePattern.of("dd/mm/yyyy")!!
        assertEquals(CalendarDate(2024, 2, 9), pattern.parse(" 9/2/2024 "))
        for (wrong in listOf("30/02/2024", "29/02/2023", "9/2/24", "9/2/2024x", "2024-02-09", "")) assertNull(pattern.parse(wrong), wrong)
        assertEquals(1950, DatePattern.of("d/m/yy")!!.parse("1/1/50")?.year)
        for (layout in listOf("HH:MM", "dd/mm", "ddd d/m/yyyy", "dd/mm/yyyy HH:MM")) assertNull(DatePattern.of(layout), layout)
    }

    @Test
    fun epochDaysRoundTrip() {
        assertEquals(0L, CalendarDate(1970, 1, 1).toEpochDay())
        assertEquals(20_813L, CalendarDate(2026, 12, 26).toEpochDay())
        for (day in -200_000L..200_000L step 37) assertEquals(day, CalendarDate.ofEpochDay(day).toEpochDay())
    }

    @Test
    fun valuesAreCheckedAgainstTheField() {
        assertEquals(FieldProblem.Missing, field { copy(required = true) }.problem(""))
        assertNull(field().problem())
        assertEquals(FieldProblem.TooLong(3), field { copy(maxLength = 3) }.problem("four"))
        val number = field { copy(format = FieldFormat.Number(2)) }
        for (good in listOf("1", "-2.5", ".5", "1,5")) assertNull(number.problem(good), good)
        for (bad in listOf("a", "1.2.3", "-")) assertEquals(FieldProblem.NotANumber, number.problem(bad), bad)
        val list = field(FieldKind.ListBox) { copy(options = listOf(FieldOption("a", "A"), FieldOption("b", "B"))) }
        assertEquals(FieldProblem.TooManyChoices, list.problem("a", "b"))
        assertNull(list.copy(multiSelect = true).problem("a", "b"))
        assertEquals(FieldProblem.NotAnOption, list.problem("c"))
        assertNull(list.copy(kind = FieldKind.Dropdown, editable = true).problem("c"))
    }

    @Test
    fun typingMergesIntoOneUndoStep() {
        val name = field { copy(values = listOf("old")) }
        val tick = field(FieldKind.Checkbox) { copy(name = "tick") }
        val stack = CommandStack(FormDraft())
            .execute(SetFieldCommand(name, listOf("old"), listOf("n")))
            .execute(SetFieldCommand(name, listOf("n"), listOf("new")))
            .execute(SetFieldCommand(tick, emptyList(), listOf("On")))
        assertEquals(mapOf("field" to listOf("new"), "tick" to listOf("On")), stack.state.changes)
        assertEquals(mapOf("field" to listOf("new")), stack.undo().state.changes)
        assertEquals(emptyMap(), stack.undo().undo().state.changes)
        assertEquals(stack.state, stack.undo().undo().redo().redo().state)
    }

    @Test
    fun problemsLeaveOutFieldsThatCannotBeFilled() {
        val needed = field { copy(required = true) }
        val form = DocumentForm(listOf(needed, needed.copy(name = "fixed", readOnly = true), field(FieldKind.Signature) { copy(name = "sign", required = true) }))
        assertEquals(setOf("field"), FormDraft().problems(form).keys)
        assertEquals(emptyMap(), FormDraft(mapOf("field" to listOf("x"))).problems(form))
    }
}
