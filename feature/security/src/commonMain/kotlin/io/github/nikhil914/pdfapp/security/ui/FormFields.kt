package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.CalendarDate
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.FieldFormat
import io.github.nikhil914.pdfapp.domain.FieldKind
import io.github.nikhil914.pdfapp.domain.FieldOption
import io.github.nikhil914.pdfapp.domain.FieldWidget
import io.github.nikhil914.pdfapp.domain.FormField
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.security.SecurityState
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.explanation
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.cancel
import io.github.nikhil914.pdfapp.security.resources.choose_date
import io.github.nikhil914.pdfapp.security.resources.no_choice
import io.github.nikhil914.pdfapp.security.resources.ok
import io.github.nikhil914.pdfapp.security.resources.selected
import io.github.nikhil914.pdfapp.security.resources.show_choices
import kotlin.math.min
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** The fillable fields of one page, laid over the drawn page. */
@Composable
internal fun FormFields(store: SecurityStore, state: SecurityState, page: Int, mapper: CoordinateMapper) {
    val scale = mapper.toView(PdfRect(0f, 0f, 1f, 1f)).width
    for (field in state.form.fields) {
        if (!field.fillable) continue
        field.widgets.forEachIndexed { index, widget ->
            if (widget.page != page) return@forEachIndexed
            key(field.name, index) {
                Box(Modifier.at(mapper.toView(widget.rect)).semantics { contentDescription = field.label }) {
                    when (field.kind) {
                        FieldKind.Text -> TextFieldBox(store, state, field, scale)
                        FieldKind.Checkbox, FieldKind.Radio -> ToggleBox(store, state, field, widget)
                        FieldKind.Dropdown -> if (field.editable) TextFieldBox(store, state, field, scale) else ChoiceBox(store, state, field, scale)
                        FieldKind.ListBox -> ChoiceBox(store, state, field, scale)
                        FieldKind.Button, FieldKind.Signature -> Unit
                    }
                }
            }
        }
    }
}

/** Places a box over [rect], in pixels from the corner of the page. */
@Composable
internal fun Modifier.at(rect: ViewRect): Modifier = with(LocalDensity.current) {
    offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }.size(rect.width.toDp(), rect.height.toDp())
}

@Composable
private fun TextFieldBox(store: SecurityStore, state: SecurityState, field: FormField, scale: Float) {
    val value = state.valuesOf(field).firstOrNull().orEmpty()
    var text by remember { mutableStateOf(TextFieldValue(value)) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val problem = state.problemOf(field)
    // The page shows stored values itself, in the font of the form.
    val shown = focused || field.name in state.draft.changes

    fun change(next: TextFieldValue) {
        val limit = field.maxLength
        if (limit != null && next.text.length > limit && next.text.length > text.text.length) return
        val changed = next.text != text.text
        text = next
        if (changed) store.setField(field, listOf(next.text).filter { it.isNotEmpty() })
    }

    LaunchedEffect(value) {
        // Undo and other changes from outside; what is typed here has already reached the store.
        val current = store.state.value.valuesOf(field).firstOrNull().orEmpty()
        if (current != text.text) text = TextFieldValue(current, TextRange(current.length))
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(if (shown) Color.White else FIELD_TINT)
            .border(1.dp, if (problem != null) MaterialTheme.colorScheme.error else if (focused) FIELD_EDGE else Color.Transparent),
        verticalAlignment = if (field.multiline) Alignment.Top else Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = text,
            onValueChange = ::change,
            singleLine = !field.multiline,
            textStyle = fieldText(scale, if (shown) Color.Black else Color.Transparent, field.multiline),
            cursorBrush = SolidColor(FIELD_EDGE),
            visualTransformation = if (field.password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 2.dp)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Tab) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                    }
                    true
                }
                // The reader scrolls with the space bar and the arrow keys; menu shortcuts must get through.
                .onKeyEvent { it.key !in PAGE_KEYS && !it.isCtrlPressed && !it.isMetaPressed && !it.isAltPressed },
        )
        if (focused) {
            (field.format as? FieldFormat.Date)?.let { format ->
                DateButton(format.pattern.parse(text.text)) { date -> change(TextFieldValue(format.pattern.format(date))) }
            }
            if (field.options.isNotEmpty()) OptionsButton(field.options) { change(TextFieldValue(it.value)) }
        }
    }
    if (problem != null && focused) Note(problem.explanation)
}

@Composable
private fun fieldText(scale: Float, color: Color, multiline: Boolean): TextStyle {
    // Forms rarely use more than 12 points.
    val size = with(LocalDensity.current) { ((if (multiline) 11f else 12f) * scale).toSp() }
    return TextStyle(color = color, fontSize = size)
}

/** A line under a field, on top of the page. */
@Composable
private fun Note(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Text(
            text,
            Modifier.offset(y = 22.dp).background(MaterialTheme.colorScheme.errorContainer).padding(4.dp, 1.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(current: CalendarDate?, onDate: (CalendarDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Icon(Icons.Default.DateRange, stringResource(Res.string.choose_date), Modifier.size(20.dp).clickable { open = true }, tint = FIELD_EDGE)
    if (!open) return
    val picker = rememberDatePickerState(initialSelectedDateMillis = current?.let { it.toEpochDay() * DAY })
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton({
                open = false
                picker.selectedDateMillis?.let { onDate(CalendarDate.ofEpochDay(it.floorDiv(DAY))) }
            }) { Text(stringResource(Res.string.ok)) }
        },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(Res.string.cancel)) } },
    ) { DatePicker(picker) }
}

@Composable
private fun OptionsButton(options: List<FieldOption>, onOption: (FieldOption) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Icon(Icons.Default.ArrowDropDown, stringResource(Res.string.show_choices), Modifier.size(20.dp).clickable { open = true }, tint = FIELD_EDGE)
        DropdownMenu(open, { open = false }) {
            for (option in options) {
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onOption(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun ChoiceBox(store: SecurityStore, state: SecurityState, field: FormField, scale: Float) {
    var open by remember { mutableStateOf(false) }
    val values = state.valuesOf(field)
    val shown = field.name in state.draft.changes
    Box(
        Modifier.fillMaxSize().background(if (shown) Color.White else FIELD_TINT).clickable(role = Role.DropdownList) { open = true },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (shown) {
            Text(
                field.options.filter { it.value in values }.joinToString { it.label },
                Modifier.padding(horizontal = 2.dp),
                style = fieldText(scale, Color.Black, multiline = false),
                maxLines = if (field.kind == FieldKind.ListBox) Int.MAX_VALUE else 1,
            )
        }
        DropdownMenu(open, { open = false }) {
            if (!field.required && !field.multiSelect) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.no_choice)) },
                    onClick = {
                        open = false
                        store.setField(field, emptyList())
                    },
                )
            }
            for (option in field.options) {
                val chosen = option.value in values
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = { if (chosen) Icon(Icons.Default.Check, stringResource(Res.string.selected)) },
                    onClick = {
                        if (field.multiSelect) {
                            store.setField(field, if (chosen) values - option.value else values + option.value)
                        } else {
                            open = false
                            store.setField(field, listOf(option.value))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ToggleBox(store: SecurityStore, state: SecurityState, field: FormField, widget: FieldWidget) {
    val option = widget.option ?: return
    val chosen = option in state.valuesOf(field)
    val radio = field.kind == FieldKind.Radio
    val shown = field.name in state.draft.changes
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                if (!shown) return@drawBehind drawRect(FIELD_TINT)
                if (radio) drawOval(Color.White) else drawRect(Color.White)
                val edge = Stroke(1.dp.toPx())
                if (radio) drawOval(Color.Black, style = edge) else drawRect(Color.Black, style = edge)
                if (!chosen) return@drawBehind
                if (radio) {
                    drawCircle(Color.Black, min(size.width, size.height) / 4)
                } else {
                    drawPath(tick(size), Color.Black, style = Stroke(min(size.width, size.height) / 8))
                }
            }
            .clickable(role = if (radio) Role.RadioButton else Role.Checkbox) {
                store.setField(field, if (chosen && !radio) emptyList() else listOf(option))
            },
    )
}

private fun tick(size: Size) = Path().apply {
    val start = Offset(size.width * 0.2f, size.height * 0.55f)
    moveTo(start.x, start.y)
    lineTo(size.width * 0.42f, size.height * 0.76f)
    lineTo(size.width * 0.8f, size.height * 0.26f)
}

private val FIELD_TINT = Color(0x2E3B7DDD)
private val FIELD_EDGE = Color(0xFF2B62B8)
private val PAGE_KEYS = setOf(Key.PageUp, Key.PageDown, Key.Escape)
private const val DAY = 86_400_000L
