package io.github.nikhil914.pdfapp.scan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.scan.resources.Res
import io.github.nikhil914.pdfapp.scan.resources.cancel
import io.github.nikhil914.pdfapp.scan.resources.corner_bottom_left
import io.github.nikhil914.pdfapp.scan.resources.corner_bottom_right
import io.github.nikhil914.pdfapp.scan.resources.corner_top_left
import io.github.nikhil914.pdfapp.scan.resources.corner_top_right
import io.github.nikhil914.pdfapp.scan.resources.corners_title
import io.github.nikhil914.pdfapp.scan.resources.done
import io.github.nikhil914.pdfapp.scan.resources.photo_missing
import io.github.nikhil914.pdfapp.scan.resources.whole_photo
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min
import kotlin.math.roundToInt

private val LABELS = listOf(Res.string.corner_top_left, Res.string.corner_top_right, Res.string.corner_bottom_right, Res.string.corner_bottom_left)

/** Keeps the corners where they were dragged when a phone is turned. */
private val QuadSaver = listSaver<Quad, Float>(
    save = { quad -> quad.corners.flatMap { listOf(it.x, it.y) } },
    restore = { values -> values.chunked(2) { (x, y) -> Corner(x, y) }.let { Quad(it[0], it[1], it[2], it[3]) } },
)

/** The photo as it was taken, with four corners to drag onto those of the paper. */
@Composable
internal fun CornerEditor(store: ScanStore, page: ScanPage, onCancel: () -> Unit, onDone: (Quad) -> Unit) {
    var sheet by rememberSaveable(stateSaver = QuadSaver) { mutableStateOf(page.sheet) }
    val picture by produceState<Picture>(Picture.Loading, page.photo) {
        value = store.photo(page, PHOTO_SIDE)?.let(Picture::Ready) ?: Picture.Missing
    }
    Column {
        Text(
            stringResource(Res.string.corners_title),
            Modifier.padding(Space.Large, Space.Medium).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val photo = picture) {
                Picture.Loading -> Unit
                Picture.Missing -> Icon(AppIcons.Warning, stringResource(Res.string.photo_missing))
                is Picture.Ready -> SheetFrame(photo.image, sheet) { sheet = it }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                Modifier.fillMaxWidth().padding(Space.Medium, Space.Small),
                horizontalArrangement = Arrangement.spacedBy(Space.Small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onCancel) { Text(stringResource(Res.string.cancel)) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    TextButton({ sheet = Quad.Whole }, enabled = sheet != Quad.Whole) { Text(stringResource(Res.string.whole_photo)) }
                }
                Button({ onDone(sheet) }, enabled = picture is Picture.Ready) { Text(stringResource(Res.string.done)) }
            }
        }
    }
}

@Composable
private fun SheetFrame(photo: ImageBitmap, sheet: Quad, onChange: (Quad) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val density = LocalDensity.current
    // Room for the handles of corners that lie on the edge of the photo.
    val margin = with(density) { TouchTarget.toPx() / 2 }
    val scale = min((width - 2 * margin) / photo.width, (height - 2 * margin) / photo.height)
    if (scale <= 0f) return@BoxWithConstraints
    val size = Size(photo.width * scale, photo.height * scale)
    val place = Rect(Offset((width - size.width) / 2, (height - size.height) / 2), size)
    fun onScreen(corner: Corner) = Offset(place.left + corner.x * place.width, place.top + corner.y * place.height)

    var held by remember { mutableStateOf<Int?>(null) }
    val latest by rememberUpdatedState(sheet)
    val line = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        drawPhoto(photo, place)
        val outline = Path().apply {
            sheet.corners.map(::onScreen).forEachIndexed { index, at -> if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) }
            close()
        }
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(place)
            addPath(outline)
        }
        drawPath(outside, Color.Black.copy(alpha = 0.45f))
        drawPath(outline, line, style = Stroke(2.dp.toPx()))
        held?.let { drawMagnifier(photo, place, onScreen(sheet.corners[it]), line) }
    }
    for ((index, corner) in sheet.corners.withIndex()) {
        var focused by remember { mutableStateOf(false) }
        val at = onScreen(corner)
        val label = stringResource(LABELS[index])
        Canvas(
            Modifier
                .offset { IntOffset((at.x - margin).roundToInt(), (at.y - margin).roundToInt()) }
                .size(TouchTarget)
                .semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    val (x, y) = when (event.key) {
                        Key.DirectionLeft -> -KEY_STEP to 0f
                        Key.DirectionRight -> KEY_STEP to 0f
                        Key.DirectionUp -> 0f to -KEY_STEP
                        Key.DirectionDown -> 0f to KEY_STEP
                        else -> return@onKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) latest.corners[index].let { onChange(latest.move(index, it.x + x, it.y + y)) }
                    true
                }
                .focusable()
                .pointerInput(place, index) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        held = index
                        // The handle moves along, so what counts is how far the finger is from where it was on it.
                        val grip = down.position
                        drag(down.id) { change ->
                            change.consume()
                            val shown = onScreen(latest.corners[index])
                            val x = (shown.x + change.position.x - grip.x - place.left) / place.width
                            val y = (shown.y + change.position.y - grip.y - place.top) / place.height
                            onChange(latest.move(index, x, y))
                        }
                        held = null
                    }
                },
        ) {
            drawCircle(Color.White, HANDLE.toPx())
            drawCircle(line, HANDLE.toPx(), style = Stroke((if (focused || held == index) 5.dp else 3.dp).toPx()))
        }
    }
}

private fun DrawScope.drawPhoto(photo: ImageBitmap, place: Rect) = drawImage(
    photo,
    dstOffset = IntOffset(place.left.roundToInt(), place.top.roundToInt()),
    dstSize = IntSize(place.width.roundToInt().coerceAtLeast(1), place.height.roundToInt().coerceAtLeast(1)),
)

/** A finger hides the very corner it is meant to hit, so that spot is shown larger at the top, on the other side. */
private fun DrawScope.drawMagnifier(photo: ImageBitmap, place: Rect, at: Offset, line: Color) {
    val radius = MAGNIFIER.toPx()
    val gap = 12.dp.toPx()
    val centre = Offset(if (at.x < size.width / 2) size.width - radius - gap else radius + gap, radius + gap)
    val glass = Path().apply { addOval(Rect(centre, radius)) }
    clipPath(glass) {
        drawRect(Color.Black, centre - Offset(radius, radius), Size(radius * 2, radius * 2))
        val shift = centre - (at - place.topLeft) * ZOOM
        drawPhoto(photo, Rect(shift, place.size * ZOOM))
    }
    drawCircle(line, radius, centre, style = Stroke(3.dp.toPx()))
    val arm = 8.dp.toPx()
    drawLine(line, centre - Offset(arm, 0f), centre + Offset(arm, 0f), 2.dp.toPx())
    drawLine(line, centre - Offset(0f, arm), centre + Offset(0f, arm), 2.dp.toPx())
}

private val HANDLE = 11.dp
private val MAGNIFIER = 56.dp
private const val ZOOM = 2.5f
private const val KEY_STEP = 0.004f
private const val PHOTO_SIDE = 1600
