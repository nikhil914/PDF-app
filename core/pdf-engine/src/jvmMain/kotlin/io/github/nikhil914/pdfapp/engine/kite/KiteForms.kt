@file:OptIn(KiteRawApi::class)

package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.DatePattern
import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.FieldFormat
import io.github.nikhil914.pdfapp.domain.FieldKind
import io.github.nikhil914.pdfapp.domain.FieldOption
import io.github.nikhil914.pdfapp.domain.FieldWidget
import io.github.nikhil914.pdfapp.domain.FormField
import io.github.nikhil914.pdfapp.engine.FilledForm
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.yuroyami.kitepdf.PdfAction
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfFormField
import io.github.yuroyami.kitepdf.PdfFormField.FieldType
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfBoolean
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.writer.PdfEditor
import java.nio.charset.Charset

private const val REQUIRED = 1 shl 1
private const val PASSWORD = 1 shl 13
private const val RADIO = 1 shl 15
private const val PUSH_BUTTON = 1 shl 16

/** Annotation flags: hidden, and not shown on screen. */
private const val UNSEEN = 0x02 or 0x20
private const val OFF = "Off"
private const val DEFAULT_ON = "On"

internal fun readForm(document: PdfDocument): DocumentForm {
    val pageOf = HashMap<PdfReference, Int>()
    for (page in document.pages) for (reference in page.annotationReferences) pageOf.putIfAbsent(reference, page.index)
    val source = document.formFields
    return DocumentForm(
        fields = source.map { it.toDomain(document, pageOf) }.distinctBy { it.name },
        calculated = source.any { field -> field.widgets.any { it.additionalActions?.calculate != null } },
        xfa = document.acroForm?.hasXfa == true,
    )
}

private fun PdfFormField.toDomain(document: PdfDocument, pageOf: Map<PdfReference, Int>): FormField {
    val kind = when (type) {
        FieldType.Text -> FieldKind.Text
        FieldType.Choice -> if (isCombo) FieldKind.Dropdown else FieldKind.ListBox
        FieldType.Button -> when {
            flags and PUSH_BUTTON != 0 -> FieldKind.Button
            flags and RADIO != 0 -> FieldKind.Radio
            else -> FieldKind.Checkbox
        }
        FieldType.Signature, FieldType.Unknown -> FieldKind.Signature
    }
    val toggles = kind == FieldKind.Checkbox || kind == FieldKind.Radio
    val states = if (toggles) widgets.map { it.onStateName ?: DEFAULT_ON.takeIf { widgets.size == 1 } } else emptyList()
    return FormField(
        name = fullyQualifiedName,
        label = tooltip?.ifBlank { null } ?: partialName?.ifBlank { null } ?: fullyQualifiedName,
        kind = kind,
        widgets = widgets.mapIndexedNotNull { index, widget ->
            val reference = widget.reference ?: return@mapIndexedNotNull null
            val page = pageOf[reference] ?: return@mapIndexedNotNull null
            val rect = widget.rect ?: return@mapIndexedNotNull null
            val annotationFlags = (document.resolve(reference) as? PdfDictionary)?.getInt("F") ?: 0
            if (annotationFlags.toInt() and UNSEEN != 0) return@mapIndexedNotNull null
            FieldWidget(page, rect.toDomain(), states.getOrNull(index))
        },
        values = when {
            toggles -> chosenState(value, states)
            type == FieldType.Choice -> choiceValues(choiceSelection).filter { it.isNotEmpty() }
            else -> listOfNotNull(value?.ifEmpty { null })
        },
        defaults = when {
            toggles -> chosenState(defaultValue, states)
            type == FieldType.Choice -> choiceValues(defaultChoiceSelection).filter { it.isNotEmpty() }
            else -> listOfNotNull(defaultValue?.ifEmpty { null })
        },
        options = when {
            toggles -> states.mapIndexedNotNull { index, state -> state?.let { FieldOption(it, options.getOrNull(index) ?: it) } }.distinctBy { it.value }
            else -> choiceOptions.map { FieldOption(it.exportValue, it.label) }
        },
        required = flags and REQUIRED != 0,
        readOnly = isReadOnly,
        multiline = isMultiline,
        password = kind == FieldKind.Text && flags and PASSWORD != 0,
        multiSelect = isMultiSelect,
        editable = isEditableCombo,
        maxLength = maxLength?.takeIf { it > 0 },
        format = if (kind == FieldKind.Text) format() else null,
    )
}

private fun PdfFormField.chosenState(stored: String?, states: List<String?>): List<String> {
    if (stored == null || stored == OFF) return emptyList()
    // Some writers store the export value from /Opt instead of the state's name.
    val state = if (stored in states) stored else states.getOrNull(options.indexOf(stored))
    return listOfNotNull(state)
}

/** Acrobat attaches a format to a field as a call to one of its built-in script functions. */
private fun PdfFormField.format(): FieldFormat? {
    val actions = additionalActions ?: return null
    val scripts = listOfNotNull(actions.format, actions.keystroke).filterIsInstance<PdfAction.JavaScript>().map { it.script }
    for (script in scripts) {
        DATE_CALL.find(script)?.let { call -> return DatePattern.of(call.groupValues[1])?.let(FieldFormat::Date) }
        NUMBER_CALL.find(script)?.let { return FieldFormat.Number(it.groupValues[1].toInt()) }
    }
    return null
}

private val DATE_CALL = Regex("""AFDate_(?:Format|Keystroke)Ex\(\s*["']([^"']*)["']""")
private val NUMBER_CALL = Regex("""AFNumber_(?:Format|Keystroke)\(\s*(\d{1,2})""")

internal fun fillForm(document: PdfDocument, editor: PdfEditor, values: Map<String, List<String>>): FilledForm {
    val form = readForm(document).fields.associateBy { it.name }
    val unsupported = ArrayList<String>()
    for ((name, chosen) in values) {
        val field = requireNotNull(form[name]) { "no field $name" }
        require(field.fillable) { "$name cannot be filled" }
        val filled = chosen.filter { it.isNotEmpty() }
        val problem = field.copy(required = false).problemWith(filled)
        require(problem == null) { "$name: $problem" }
        val target = document.formFields.first { it.fullyQualifiedName == name }
        when (field.kind) {
            FieldKind.Text -> editor.setTextFieldValue(target, filled.firstOrNull().orEmpty())
            FieldKind.Checkbox, FieldKind.Radio -> editor.setButtonValue(target, filled.firstOrNull() ?: OFF)
            FieldKind.Dropdown, FieldKind.ListBox ->
                if (filled.size > 1) {
                    check(editor.importFormData(xfdf(name, filled)).isEmpty()) { "$name was not stored" }
                } else {
                    editor.setChoiceValue(target, filled.firstOrNull().orEmpty())
                }
            FieldKind.Button, FieldKind.Signature -> Unit
        }
        val shown = filled.map { value -> field.options.find { it.value == value }?.label ?: value }
        if (field.kind !in TOGGLES && shown.any { text -> text.any { !it.isDrawable() } }) unsupported += field.label
    }
    val stale = document.acroForm?.hasXfa == true
    // Other readers redraw a field from its value when asked, with fonts of their own.
    if (values.isNotEmpty() && (stale || unsupported.isNotEmpty())) {
        updateForm(document, editor) { form ->
            form.remove("XFA")
            form["NeedAppearances"] = PdfBoolean(unsupported.isNotEmpty())
        }
    }
    return FilledForm(editor.saveIncremental(), unsupported)
}

/** Draws fields that have a value but no appearance, which flattening would leave out. Null when there are none. */
internal fun drawMissingFields(document: PdfDocument, editor: PdfEditor): ByteArray? {
    val redraws = document.acroForm?.needAppearances == true
    var changed = false
    for (field in document.formFields) {
        val value = field.value?.ifEmpty { null } ?: continue
        if (field.type != FieldType.Text && field.type != FieldType.Choice) continue
        val drawn = field.widgets.all { widget ->
            val dictionary = widget.reference?.let(document::resolve) as? PdfDictionary
            dictionary?.getDict("AP", document)?.get("N") != null
        }
        if (drawn && !redraws) continue
        if (!value.all(Char::isDrawable)) throw PdfSecurityException(PdfSecurityException.Reason.UnsupportedText)
        if (drawn) continue
        if (field.type == FieldType.Text) editor.setTextFieldValue(field, value) else editor.setChoiceValue(field, value)
        changed = true
    }
    return if (changed) editor.saveIncremental() else null
}

/** Takes out what is left of a flattened form: empty and hidden fields. */
internal fun removeFields(document: PdfDocument, editor: PdfEditor) {
    for (page in document.pages) for (reference in page.annotationReferences) {
        if ((document.resolve(reference) as? PdfDictionary)?.getName("Subtype") == "Widget") editor.removeAnnotation(page, reference)
    }
    if (document.catalog["AcroForm"] != null) {
        editor.updateObject(document.trailer["Root"] as PdfReference, PdfDictionary(document.catalog.map - "AcroForm"))
    }
}

internal fun dropXfa(document: PdfDocument, editor: PdfEditor) = updateForm(document, editor) { it.remove("XFA") }

/** Overwrites what this editor changed in the form dictionary before. */
private fun updateForm(document: PdfDocument, editor: PdfEditor, change: (LinkedHashMap<String, PdfObject>) -> Unit) {
    val form = PdfDictionary(LinkedHashMap((document.acroForm ?: return).raw.map).also(change))
    val reference = document.catalog.getRef("AcroForm")
    if (reference != null) {
        editor.updateObject(reference, form)
    } else {
        val root = document.trailer["Root"] as PdfReference
        editor.updateObject(root, PdfDictionary(document.catalog.map + ("AcroForm" to form)))
    }
}

private fun xfdf(name: String, values: List<String>): ByteArray = buildString {
    append("<xfdf xmlns=\"http://ns.adobe.com/xfdf/\" xml:space=\"preserve\"><fields><field name=\"").append(escape(name)).append("\">")
    for (value in values) append("<value>").append(escape(value)).append("</value>")
    append("</field></fields></xfdf>")
}.encodeToByteArray()

private fun escape(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private val TOGGLES = setOf(FieldKind.Checkbox, FieldKind.Radio)
private val WINDOWS_LATIN = Charset.forName("windows-1252")

internal fun Char.isDrawable(): Boolean = this in "\n\r\t" || WINDOWS_LATIN.newEncoder().canEncode(this)
