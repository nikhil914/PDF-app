package io.github.nikhil914.pdfapp.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.Motion
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.page_of
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * A handle at the edge of the canvas for going through a long document, with a preview of the page
 * it is at. It shows while the pages move. Screen readers use the page number and the contents instead.
 */
@Composable
internal fun PageScrubber(session: ReaderSession, state: ReaderState) {
    val viewport = session.viewport
    if (state.pageCount < FEWEST_PAGES) return
    var held by remember(session) { mutableStateOf<Float?>(null) }
    var moving by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        snapshotFlow { viewport.offset }.drop(1).collectLatest {
            moving = true
            delay(HIDE_AFTER)
            moving = false
        }
    }
    AnimatedVisibility(
        moving || held != null,
        Modifier.fillMaxSize().clearAndSetSemantics {},
        enter = fadeIn(Motion.quick()),
        exit = fadeOut(Motion.standard()),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
            val thumb = with(LocalDensity.current) { TouchTarget.toPx() }

            fun track() = (viewport.size.height - viewport.coveredTop - viewport.coveredBottom - thumb).coerceAtLeast(1f)
            Row(
                Modifier.offset { IntOffset(0, (viewport.coveredTop + (held ?: viewport.progress) * track()).roundToInt()) },
                horizontalArrangement = Arrangement.spacedBy(Space.Medium),
            ) {
                held?.let { Bubble(session, state, Modifier.offset(y = -BubbleRise * it)) }
                Box(
                    Modifier
                        .height(TouchTarget)
                        .widthIn(min = TouchTarget)
                        .pointerInput(session) {
                            detectVerticalDragGestures(
                                onDragStart = { held = viewport.progress },
                                onDragEnd = { held = null },
                                onDragCancel = { held = null },
                            ) { change, by ->
                                change.consume()
                                val next = ((held ?: viewport.progress) + by / track()).coerceIn(0f, 1f)
                                held = next
                                val page = (next * (viewport.pageCount - 1)).roundToInt()
                                if (page != viewport.currentPage) viewport.goTo(page)
                            }
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 3.dp,
                    ) {
                        Text(
                            "${state.currentPage + 1}",
                            Modifier.padding(Space.Medium, Space.Small),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Bubble(session: ReaderSession, state: ReaderState, modifier: Modifier) {
    val page = state.currentPage
    val size = state.pageSizes.getOrNull(page) ?: return
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        Column(Modifier.padding(Space.Small), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(104.dp).aspectRatio((size.width / size.height).coerceIn(0.5f, 2f)).background(Color.White)) {
                session.images.revision
                session.images.preview(page)?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
            Text(
                stringResource(Res.string.page_of, page + 1, state.pageCount),
                Modifier.padding(top = Space.XSmall),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** How far the preview is above the handle at the end of the document, so that it stays on screen. */
private val BubbleRise = 132.dp
private const val FEWEST_PAGES = 4
private const val HIDE_AFTER = 1_200L
