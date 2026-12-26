package io.github.nikhil914.pdfapp.domain

enum class FieldKind { Text, Checkbox, Radio, Dropdown, ListBox, Button, Signature }

/** A choice of a dropdown, list or radio group. [value] is what the form stores, [label] what it shows. */
data class FieldOption(val value: String, val label: String)

/** One place a field is drawn. [option] is the value this button of a checkbox or radio group stands for. */
data class FieldWidget(val page: Int, val rect: PdfRect, val option: String? = null)

/** What a text field says its value must look like. */
sealed interface FieldFormat {
    data class Date(val pattern: DatePattern) : FieldFormat

    data class Number(val decimals: Int) : FieldFormat
}

/**
 * A form field. [name] identifies it in the document. Text fields hold one value, buttons the chosen
 * option, and choices the chosen options; an empty list is a blank field.
 */
data class FormField(
    val name: String,
    val label: String,
    val kind: FieldKind,
    val widgets: List<FieldWidget>,
    val values: List<String> = emptyList(),
    val defaults: List<String> = emptyList(),
    val options: List<FieldOption> = emptyList(),
    val required: Boolean = false,
    val readOnly: Boolean = false,
    val multiline: Boolean = false,
    val password: Boolean = false,
    val multiSelect: Boolean = false,
    /** A dropdown that also takes text that is not one of its options. */
    val editable: Boolean = false,
    val maxLength: Int? = null,
    val format: FieldFormat? = null,
) {
    val fillable: Boolean get() = !readOnly && kind != FieldKind.Button && kind != FieldKind.Signature

    /** Why [values] cannot be stored in this field, or null when they can. */
    fun problemWith(values: List<String>): FieldProblem? {
        val filled = values.filter { it.isNotEmpty() }
        if (filled.isEmpty()) return if (required) FieldProblem.Missing else null
        return when (kind) {
            FieldKind.Text -> textProblem(filled.first())
            FieldKind.Dropdown, FieldKind.ListBox, FieldKind.Radio, FieldKind.Checkbox -> when {
                filled.size > 1 && !multiSelect -> FieldProblem.TooManyChoices
                !editable && filled.any { value -> options.none { it.value == value } } -> FieldProblem.NotAnOption
                else -> null
            }
            FieldKind.Button, FieldKind.Signature -> null
        }
    }

    private fun textProblem(value: String): FieldProblem? = when {
        maxLength != null && value.length > maxLength -> FieldProblem.TooLong(maxLength)
        format is FieldFormat.Date && format.pattern.parse(value) == null -> FieldProblem.NotADate(format.pattern.text)
        format is FieldFormat.Number && !NUMBER.matches(value.trim()) -> FieldProblem.NotANumber
        else -> null
    }

    private companion object {
        val NUMBER = Regex("""[+-]?(\d+([.,]\d*)?|[.,]\d+)""")
    }
}

sealed interface FieldProblem {
    data object Missing : FieldProblem

    data object NotANumber : FieldProblem

    data object NotAnOption : FieldProblem

    data object TooManyChoices : FieldProblem

    data class TooLong(val limit: Int) : FieldProblem

    data class NotADate(val pattern: String) : FieldProblem
}

data class DocumentForm(
    val fields: List<FormField>,
    /** Some values are worked out by scripts in the document, which this app does not run. */
    val calculated: Boolean = false,
    /** The document also carries an XFA form, which is dropped once a value changes. */
    val xfa: Boolean = false,
)

/** Values typed into a form and not yet written to the document, by field name. */
data class FormDraft(val changes: Map<String, List<String>> = emptyMap()) {
    fun valuesOf(field: FormField): List<String> = changes[field.name] ?: field.values

    fun problems(form: DocumentForm): Map<String, FieldProblem> = buildMap {
        for (field in form.fields) {
            if (field.fillable) field.problemWith(valuesOf(field))?.let { put(field.name, it) }
        }
    }
}

/** Sets one field. Typing in the same field merges into one step. */
data class SetFieldCommand(
    val target: FormField,
    val before: List<String>,
    val after: List<String>,
) : Command<FormDraft> {
    override val label: String get() = "Fill ${target.label}"

    override fun apply(state: FormDraft): FormDraft = state.with(after)

    override fun revert(state: FormDraft): FormDraft = state.with(before)

    override fun mergeWith(next: Command<FormDraft>): Command<FormDraft>? =
        if (target.kind == FieldKind.Text && next is SetFieldCommand && next.target.name == target.name) {
            copy(after = next.after)
        } else {
            null
        }

    private fun FormDraft.with(values: List<String>) =
        copy(changes = if (values == target.values) changes - target.name else changes + (target.name to values))
}
