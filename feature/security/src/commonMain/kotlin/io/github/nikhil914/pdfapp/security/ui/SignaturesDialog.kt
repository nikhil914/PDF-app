package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppSheet
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolBadge
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.security.SavedSignature
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.dancing_script
import io.github.nikhil914.pdfapp.security.resources.sign_advanced
import io.github.nikhil914.pdfapp.security.resources.sign_black_ink
import io.github.nikhil914.pdfapp.security.resources.sign_blue_ink
import io.github.nikhil914.pdfapp.security.resources.sign_cancel
import io.github.nikhil914.pdfapp.security.resources.sign_certificate
import io.github.nikhil914.pdfapp.security.resources.sign_certificate_locked
import io.github.nikhil914.pdfapp.security.resources.sign_certificate_note
import io.github.nikhil914.pdfapp.security.resources.sign_choose_picture
import io.github.nikhil914.pdfapp.security.resources.sign_clear
import io.github.nikhil914.pdfapp.security.resources.sign_copy_note
import io.github.nikhil914.pdfapp.security.resources.sign_draw
import io.github.nikhil914.pdfapp.security.resources.sign_draw_hint
import io.github.nikhil914.pdfapp.security.resources.sign_keep
import io.github.nikhil914.pdfapp.security.resources.sign_look_title
import io.github.nikhil914.pdfapp.security.resources.sign_name
import io.github.nikhil914.pdfapp.security.resources.sign_new
import io.github.nikhil914.pdfapp.security.resources.sign_nothing_found
import io.github.nikhil914.pdfapp.security.resources.sign_pad
import io.github.nikhil914.pdfapp.security.resources.sign_picture
import io.github.nikhil914.pdfapp.security.resources.sign_remove
import io.github.nikhil914.pdfapp.security.resources.sign_remove_paper
import io.github.nikhil914.pdfapp.security.resources.sign_saved
import io.github.nikhil914.pdfapp.security.resources.sign_title
import io.github.nikhil914.pdfapp.security.resources.sign_turn
import io.github.nikhil914.pdfapp.security.resources.sign_type
import io.github.nikhil914.pdfapp.security.resources.sign_unreadable
import io.github.nikhil914.pdfapp.security.resources.sign_use
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Way(val label: StringResource) { Draw(Res.string.sign_draw), Type(Res.string.sign_type), Picture(Res.string.sign_picture) }

/** Picks a stored signature or makes a new one, which is then placed on a page. A sheet on a phone, a dialog elsewhere. */
@Composable
internal fun SignaturesDialog(store: SecurityStore, picker: FilePicker, compact: Boolean) {
    val state by store.state.collectAsState()
    val saved by store.book.data.collectAsState()
    var making by remember { mutableStateOf(saved.signatures.isEmpty()) }
    var art by remember { mutableStateOf<SignatureArt?>(null) }
    var keep by remember { mutableStateOf(true) }
    val title = stringResource(if (state.signing == null) Res.string.sign_title else Res.string.sign_look_title)
    val close = { store.show(null) }

    val use: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            {
                val chosen = art ?: return@Button
                if (keep) store.keepSignature(chosen)
                store.startPlacing(chosen)
            },
            modifier,
            enabled = art != null,
        ) { Text(stringResource(Res.string.sign_use)) }
    }
    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Space.Medium)) {
            if (saved.signatures.isNotEmpty()) {
                SavedSignatures(store, saved.signatures)
                if (!making) OutlinedButton({ making = true }, Modifier.fillMaxWidth()) { Text(stringResource(Res.string.sign_new)) }
            }
            if (making || saved.signatures.isEmpty()) {
                if (saved.signatures.isNotEmpty()) Heading(Res.string.sign_new)
                NewSignature(picker) { art = it }
                Tick(Res.string.sign_keep, keep) { keep = it }
                if (compact) use(Modifier.fillMaxWidth())
            }
            if (state.signing == null) {
                if (store.signsWithCertificates) Advanced(store, state.canSign) else Small(stringResource(Res.string.sign_copy_note))
            }
        }
    }
    if (compact) return AppSheet(close, title) { body() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Box(Modifier.verticalScroll(rememberScrollState())) { body() } },
        confirmButton = { if (making || saved.signatures.isEmpty()) use(Modifier) },
        dismissButton = { TextButton(close) { Text(stringResource(Res.string.sign_cancel)) } },
    )
}

@Composable
private fun Heading(text: StringResource) =
    Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Small(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@Composable
private fun Tick(label: StringResource, ticked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = TouchTarget).toggleable(ticked, role = Role.Checkbox, onValueChange = onChange),
    horizontalArrangement = Arrangement.spacedBy(Space.Medium),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(ticked, onCheckedChange = null)
    Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SavedSignatures(store: SecurityStore, signatures: List<SavedSignature>) {
    Heading(Res.string.sign_saved)
    val use = stringResource(Res.string.sign_use)
    // One alone gets the whole width.
    val columns = if (signatures.size == 1) 1 else 2
    for (row in signatures.chunked(columns)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            for (signature in row) {
                Box(Modifier.weight(1f).height(84.dp)) {
                    SignatureView(
                        signature.art,
                        Modifier
                            .fillMaxSize()
                            .clip(PAPER_SHAPE)
                            .clickable(onClickLabel = use, role = Role.Button) { store.startPlacing(signature.art) }
                            .semantics { contentDescription = use },
                    )
                    IconAction(
                        AppIcons.Close,
                        stringResource(Res.string.sign_remove),
                        { store.forgetSignature(signature.id) },
                        Modifier.align(Alignment.TopEnd),
                        tint = Color.DarkGray,
                    )
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NewSignature(picker: FilePicker, onArt: (SignatureArt?) -> Unit) {
    var way by remember { mutableStateOf(Way.Draw) }
    var color by remember { mutableStateOf(BLACK) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Way.entries.forEachIndexed { index, option ->
            SegmentedButton(
                way == option,
                {
                    way = option
                    onArt(null)
                },
                SegmentedButtonDefaults.itemShape(index, Way.entries.size),
                Modifier.heightIn(min = TouchTarget),
            ) { Text(stringResource(option.label)) }
        }
    }
    when (way) {
        Way.Draw -> DrawPad(color, onArt)
        Way.Type -> TypedSignature(color, onArt)
        Way.Picture -> PictureSignature(picker, onArt)
    }
    if (way != Way.Picture) {
        Row {
            for ((name, value) in COLORS) ColorDot(stringResource(name), value, value == color) { color = value }
        }
    }
}

/** Signing with a certificate, which few need and which asks for more than a drawing. */
@Composable
private fun Advanced(store: SecurityStore, enabled: Boolean) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Heading(Res.string.sign_advanced)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled, role = Role.Button) { store.show(SecurityDialog.Certificate) }
            .heightIn(min = TouchTarget)
            .padding(vertical = Space.XSmall),
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(AppIcons.Protect, ToolFamily.Protect)
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.sign_certificate), style = MaterialTheme.typography.bodyLarge)
            Small(stringResource(if (enabled) Res.string.sign_certificate_note else Res.string.sign_certificate_locked))
        }
        Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Signatures are shown on white in dark mode too, since that is what they are placed on. */
private fun Modifier.paper() = background(Color.White, PAPER_SHAPE).border(1.dp, Color.LightGray, PAPER_SHAPE)

@Composable
private fun SignatureView(art: SignatureArt?, modifier: Modifier) {
    val image = art?.let { rememberSignatureImage(it) }
    Canvas(modifier.paper().padding(8.dp)) { if (art != null) drawSignature(art, image) }
}

@Composable
private fun ColorDot(name: String, value: Int, chosen: Boolean, onClick: () -> Unit) {
    val edge = if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        Modifier.size(TouchTarget).clip(CircleShape).selectable(chosen, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(38.dp).border(2.dp, edge, CircleShape))
        Box(Modifier.size(28.dp).background(Color(value or (0xFF shl 24)), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
    }
}

@Composable
private fun DrawPad(color: Int, onArt: (SignatureArt?) -> Unit) {
    var strokes by remember { mutableStateOf(emptyList<List<InkPoint>>()) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val hint = stringResource(Res.string.sign_pad)
    val pen = with(LocalDensity.current) { PEN_WIDTH.toPx() }
    val latestPen by rememberUpdatedState(pen)
    val latestColor by rememberUpdatedState(color)

    fun art() = SignatureArt.Ink(strokes, size.width.toFloat(), size.height.toFloat(), latestPen, latestColor)

    // A stroke already drawn follows the colour too.
    LaunchedEffect(color) { if (strokes.isNotEmpty()) onArt(art().trimmed()) }
    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2.6f)
                .paper()
                .clipToBounds()
                .semantics { contentDescription = hint }
                .onSizeChanged { size = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        strokes = strokes + listOf(listOf(down.inkPoint()))
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            val between = change.historical.map { InkPoint(it.position.x, it.position.y, change.inkPressure()) }
                            strokes = strokes.dropLast(1) + listOf(strokes.last() + between + change.inkPoint())
                        }
                        onArt(art().trimmed())
                    }
                },
        ) {
            drawInk(art())
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Small(stringResource(Res.string.sign_draw_hint), Modifier.weight(1f))
            TextButton(
                {
                    strokes = emptyList()
                    onArt(null)
                },
                enabled = strokes.isNotEmpty(),
            ) { Text(stringResource(Res.string.sign_clear)) }
        }
    }
}

private fun PointerInputChange.inkPoint() = InkPoint(position.x, position.y, inkPressure())

private fun PointerInputChange.inkPressure() =
    if (type == PointerType.Stylus || type == PointerType.Eraser) pressure.coerceIn(0f, 1f) else 0.5f

@Composable
private fun TypedSignature(color: Int, onArt: (SignatureArt?) -> Unit) {
    val measurer = rememberTextMeasurer()
    val styles = listOf(
        TextStyle(fontFamily = FontFamily(Font(Res.font.dancing_script))),
        TextStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
        TextStyle(fontFamily = FontFamily.SansSerif),
    )
    var text by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(0) }
    val arts = remember(text, color, styles) { styles.map { measurer.signature(text, it, color) } }
    LaunchedEffect(arts, style) { onArt(arts[style]) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.sign_name)) }, singleLine = true)
        if (text.isNotBlank()) {
            arts.forEachIndexed { index, art ->
                val edge = if (index == style) MaterialTheme.colorScheme.primary else Color.Transparent
                SignatureView(
                    art,
                    Modifier.fillMaxWidth().height(64.dp).border(2.dp, edge, RoundedCornerShape(8.dp)).clickable { style = index },
                )
            }
        }
    }
}

@Composable
private fun PictureSignature(picker: FilePicker, onArt: (SignatureArt?) -> Unit) {
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<SignatureArt.Picture?>(null) }
    var clean by remember { mutableStateOf(true) }
    var shown by remember { mutableStateOf<SignatureArt.Picture?>(null) }
    var problem by remember { mutableStateOf<StringResource?>(null) }

    fun update(picture: SignatureArt.Picture?, removePaper: Boolean) {
        source = picture
        clean = removePaper
        scope.launch {
            val result = withContext(Dispatchers.Default) { if (removePaper) picture?.withoutPaper() else picture?.cropped() }
            shown = result
            problem = if (picture != null && result == null) Res.string.sign_nothing_found else null
            onArt(result)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SignatureView(shown, Modifier.fillMaxWidth().aspectRatio(2.6f))
        problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                scope.launch {
                    val bytes = picker.pick(FileKind.Picture) ?: return@launch
                    val picture = withContext(Dispatchers.Default) { decodeImage(bytes)?.toPicture(PICTURE_LIMIT) }
                    update(picture, clean)
                    if (picture == null) problem = Res.string.sign_unreadable
                }
            }) { Text(stringResource(Res.string.sign_choose_picture)) }
            if (source != null) TextButton({ update(source?.turned(), clean) }) { Text(stringResource(Res.string.sign_turn)) }
        }
        Tick(Res.string.sign_remove_paper, clean) { update(source, it) }
    }
}

private val PAPER_SHAPE = RoundedCornerShape(8.dp)
private const val BLACK = 0x101010
private val COLORS = listOf(Res.string.sign_black_ink to BLACK, Res.string.sign_blue_ink to 0x1A3E9C)
private val PEN_WIDTH = 2.4.dp
