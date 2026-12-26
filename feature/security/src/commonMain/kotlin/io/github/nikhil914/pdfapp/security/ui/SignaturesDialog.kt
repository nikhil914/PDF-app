package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.security.SavedSignature
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.dancing_script
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.Font

private enum class Way(val label: String) { Draw("Draw"), Type("Type"), Picture("Picture") }

/** Picks a stored signature or makes a new one, which is then placed on a page. */
@Composable
internal fun SignaturesDialog(store: SecurityStore, picker: FilePicker) {
    val saved by store.book.data.collectAsState()
    var way by remember { mutableStateOf(Way.Draw) }
    var art by remember { mutableStateOf<SignatureArt?>(null) }
    var color by remember { mutableStateOf(BLACK) }
    var keep by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = { store.show(null) },
        title = { Text("Signature") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (saved.signatures.isNotEmpty()) {
                    Text("Use one you made before", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (signature in saved.signatures) SavedCard(signature, { store.startPlacing(signature.art) }) { store.forgetSignature(signature.id) }
                    }
                    Text("Or make a new one", style = MaterialTheme.typography.labelLarge)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (option in Way.entries) {
                        FilterChip(
                            way == option,
                            {
                                way = option
                                art = null
                            },
                            { Text(option.label) },
                        )
                    }
                }
                if (way != Way.Picture) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((name, value) in COLORS) ColorDot(name, value, value == color) { color = value }
                    }
                }
                when (way) {
                    Way.Draw -> DrawPad(color) { art = it }
                    Way.Type -> TypedSignature(color) { art = it }
                    Way.Picture -> PictureSignature(picker) { art = it }
                }
                Row(Modifier.clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keep, { keep = it })
                    Text("Keep it on this device for next time")
                }
                Text(
                    "Anyone can copy a signature like this. To prove who signed, sign with a certificate.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(
                {
                    val chosen = art ?: return@Button
                    if (keep) store.keepSignature(chosen)
                    store.startPlacing(chosen)
                },
                enabled = art != null,
            ) { Text("Place on the page") }
        },
        dismissButton = { TextButton({ store.show(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun SavedCard(signature: SavedSignature, onUse: () -> Unit, onForget: () -> Unit) {
    Box(Modifier.size(150.dp, 64.dp)) {
        SignatureView(signature.art, Modifier.fillMaxSize().clickable(onClickLabel = "Use this signature", onClick = onUse))
        Icon(
            Icons.Default.Close,
            "Delete this signature",
            Modifier.align(Alignment.TopEnd).size(20.dp).clickable(onClick = onForget),
            tint = Color.DarkGray,
        )
    }
}

/** Signatures are shown on white in dark mode too, since that is what they are placed on. */
private fun Modifier.paper() = background(Color.White, RoundedCornerShape(8.dp)).border(1.dp, Color.LightGray, RoundedCornerShape(8.dp))

@Composable
private fun SignatureView(art: SignatureArt?, modifier: Modifier) {
    val image = art?.let { rememberSignatureImage(it) }
    Canvas(modifier.paper().padding(8.dp)) { if (art != null) drawSignature(art, image) }
}

@Composable
private fun ColorDot(name: String, value: Int, chosen: Boolean, onClick: () -> Unit) {
    val edge = if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(Modifier.size(32.dp).border(2.dp, edge, CircleShape).padding(5.dp)) {
        Box(Modifier.fillMaxSize().background(Color(value or (0xFF shl 24)), CircleShape).clickable(onClickLabel = name, onClick = onClick))
    }
}

@Composable
private fun DrawPad(color: Int, onArt: (SignatureArt?) -> Unit) {
    var strokes by remember { mutableStateOf(emptyList<List<InkPoint>>()) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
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
            Text("Draw with a pen, finger or mouse.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(
                {
                    strokes = emptyList()
                    onArt(null)
                },
                enabled = strokes.isNotEmpty(),
            ) { Text("Clear") }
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
        OutlinedTextField(text, { text = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true)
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
    var problem by remember { mutableStateOf<String?>(null) }

    fun update(picture: SignatureArt.Picture?, removePaper: Boolean) {
        source = picture
        clean = removePaper
        scope.launch {
            val result = withContext(Dispatchers.Default) { if (removePaper) picture?.withoutPaper() else picture?.cropped() }
            shown = result
            problem = if (picture != null && result == null) "No signature stands out from the paper in this picture." else null
            onArt(result)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SignatureView(shown, Modifier.fillMaxWidth().aspectRatio(2.6f))
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                scope.launch {
                    val bytes = picker.pick(FileKind.Picture) ?: return@launch
                    val picture = withContext(Dispatchers.Default) { decodeImage(bytes)?.toPicture(PICTURE_LIMIT) }
                    update(picture, clean)
                    if (picture == null) problem = "This picture cannot be read."
                }
            }) { Text("Choose a picture…") }
            if (source != null) TextButton({ update(source?.turned(), clean) }) { Text("Turn") }
        }
        Row(Modifier.clickable { update(source, !clean) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(clean, { update(source, it) })
            Text("Remove the paper behind the ink")
        }
    }
}

private const val BLACK = 0x101010
private val COLORS = listOf("Black ink" to BLACK, "Blue ink" to 0x1A3E9C)
private val PEN_WIDTH = 2.4.dp
