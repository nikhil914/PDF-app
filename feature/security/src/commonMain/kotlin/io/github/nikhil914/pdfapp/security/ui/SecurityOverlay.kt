package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.security.Placing
import io.github.nikhil914.pdfapp.security.SecurityState
import io.github.nikhil914.pdfapp.security.SecurityStore
import io.github.nikhil914.pdfapp.security.movedBy
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.redact_unmark
import io.github.nikhil914.pdfapp.security.resources.sign_resize
import io.github.nikhil914.pdfapp.security.stretchedTo
import org.jetbrains.compose.resources.stringResource

/** Everything that is filled in, signed or marked on one page. It must cover the page exactly. */
@Composable
fun SecurityOverlay(store: SecurityStore, page: Int, mapper: CoordinateMapper, modifier: Modifier = Modifier) {
    val state by store.state.collectAsState()
    val placing = state.placing
    when {
        placing != null -> PlacingLayer(store, placing, page, mapper, modifier)
        state.redacting -> RedactionLayer(store, state, page, mapper, modifier)
        state.canFill -> Box(modifier.fillMaxSize()) { FormFields(store, state, page, mapper) }
    }
}

@Composable
private fun RedactionLayer(store: SecurityStore, state: SecurityState, page: Int, mapper: CoordinateMapper, modifier: Modifier) {
    val latest by rememberUpdatedState(mapper)
    var dragged by remember { mutableStateOf<ViewRect?>(null) }
    val edge = MaterialTheme.colorScheme.error
    Box(
        modifier
            .fillMaxSize()
            .pointerHoverIcon(PointerIcon.Crosshair)
            .pointerInput(store, page) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            // A second finger means the user wants to zoom or scroll.
                            if (event.changes.size > 1) return@awaitEachGesture
                            val change = event.changes.first()
                            change.consume()
                            val end = Offset(change.position.x.coerceIn(0f, size.width.toFloat()), change.position.y.coerceIn(0f, size.height.toFloat()))
                            if (change.pressed) {
                                dragged = between(down.position, end)
                                continue
                            }
                            val area = between(down.position, end)
                            if (area.width > SMALLEST_AREA && area.height > SMALLEST_AREA) {
                                store.mark(listOf(RedactionArea(page, latest.toPdf(area))))
                            }
                            break
                        }
                    } finally {
                        dragged = null
                    }
                }
            },
    ) {
        for (area in state.areas) {
            if (area.page != page) continue
            Box(Modifier.at(mapper.toView(area.rect)).background(MARKED).border(1.dp, edge)) {
                Icon(
                    Icons.Default.Close,
                    stringResource(Res.string.redact_unmark),
                    // Beside the corner, so that it does not hide a short line.
                    Modifier.align(Alignment.TopEnd).offset(9.dp, (-9).dp).size(18.dp).background(edge, CircleShape).clickable { store.unmark(area) },
                    tint = Color.White,
                )
            }
        }
        dragged?.let { area ->
            Canvas(Modifier.fillMaxSize()) {
                val corner = Offset(area.left, area.top)
                val extent = Size(area.width, area.height)
                drawRect(MARKED, corner, extent)
                drawRect(edge, corner, extent, style = Stroke(1.dp.toPx()))
            }
        }
    }
}

private fun between(a: Offset, b: Offset) = ViewRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))

@Composable
private fun PlacingLayer(store: SecurityStore, placing: Placing, page: Int, mapper: CoordinateMapper, modifier: Modifier) {
    val latest by rememberUpdatedState(mapper)
    BoxWithConstraints(
        modifier.fillMaxSize().pointerInput(store, page) {
            detectTapGestures { at ->
                store.placeAt(page, ViewPoint(at.x, at.y), size.width.toFloat(), size.height.toFloat(), latest)
            }
        },
    ) {
        val placement = placing.placement?.takeIf { it.page == page } ?: return@BoxWithConstraints
        val width by rememberUpdatedState(constraints.maxWidth.toFloat())
        val height by rememberUpdatedState(constraints.maxHeight.toFloat())
        val image = rememberSignatureImage(placing.art)
        val edge = MaterialTheme.colorScheme.primary
        val resize = stringResource(Res.string.sign_resize)

        // Reads the store, because several moves can arrive before the next frame.
        fun change(next: ViewRect.() -> ViewRect) {
            val current = store.state.value.placing?.placement ?: return
            store.place(current.copy(rect = latest.toPdf(latest.toView(current.rect).next())))
        }

        Box(
            Modifier
                .at(mapper.toView(placement.rect))
                .border(2.dp, edge)
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(store, page) {
                    detectDragGestures { event, amount ->
                        event.consume()
                        change { movedBy(amount.x, amount.y, width, height) }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) { drawSignature(placing.art, image) }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    // Its middle is on the corner, so half of it reaches beyond a small signature.
                    .offset(TouchTarget / 2, TouchTarget / 2)
                    .size(TouchTarget)
                    .semantics { contentDescription = resize }
                    .pointerInput(store, page) {
                        val smallest = 24.dp.toPx()
                        detectDragGestures { event, amount ->
                            event.consume()
                            change { stretchedTo(right + amount.x, smallest, width, height) }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(24.dp).background(edge, CircleShape).border(3.dp, Color.White, CircleShape)) }
        }
    }
}

private val MARKED = Color(0x80000000)
private const val SMALLEST_AREA = 4f
