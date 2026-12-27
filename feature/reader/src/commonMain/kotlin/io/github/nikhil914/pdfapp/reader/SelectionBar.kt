package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.lineIcon
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.copy
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Buttons beside the selected text. Lies over the canvas and is as large as it. */
@Composable
internal fun SelectionBar(session: ReaderSession, state: ReaderState, onCopy: () -> Unit, tools: (@Composable RowScope.() -> Unit)?) {
    val selection = state.selection ?: return
    // Not while the selection is still growing under the finger.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(selection) {
        settled = false
        delay(SETTLED_AFTER)
        settled = true
    }
    if (!settled) return
    val pages = selection.pages.mapNotNull { page -> state.content[page]?.let { page to it } }
    val places = remember(selection, pages) {
        pages.mapNotNull { (page, content) ->
            val lines = selection.rangeOn(page, content.text.length)?.let(content.text::rects).orEmpty()
            if (lines.isEmpty()) null else Place(page, content, lines.reduce(::around))
        }
    }
    val viewport = session.viewport
    Surface(
        Modifier.layout { measurable, constraints ->
            val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val gap = 12.dp.toPx()
                val top = viewport.coveredTop + gap
                val bottom = constraints.maxHeight - viewport.coveredBottom - gap
                val box = places.mapNotNull { viewport.locate(it) }.filter { it.bottom > top && it.top < bottom }
                    .ifEmpty { return@layout }
                    .reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
                val y = when {
                    box.top - gap - bar.height >= top -> box.top - gap - bar.height
                    box.bottom + gap + bar.height <= bottom -> box.bottom + gap
                    // The selection fills the screen.
                    else -> bottom - bar.height
                }
                val edge = Space.Small.toPx()
                val x = (box.center.x - bar.width / 2f).coerceAtMost(constraints.maxWidth - bar.width - edge).coerceAtLeast(edge)
                bar.place(x.roundToInt(), y.roundToInt())
            }
        },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        // A small phone has no room for all of them.
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            tools?.invoke(this)
            IconAction(CopyIcon, stringResource(Res.string.copy), onCopy)
        }
    }
}

private data class Place(val page: Int, val content: PageContent, val bounds: PdfRect)

private fun around(a: PdfRect, b: PdfRect) =
    PdfRect(minOf(a.left, b.left), minOf(a.bottom, b.bottom), maxOf(a.right, b.right), maxOf(a.top, b.top))

/** Where [place] is on the canvas, in pixels. */
private fun Viewport.locate(place: Place): Rect? {
    val page = layout.placement(place.page)?.rect ?: return null
    if (options.mode == LayoutMode.SinglePage && place.page != currentPage) return null
    val view = CoordinateMapper(place.content.geometry, scale).toView(place.bounds)
    val left = page.left - offset.x
    val top = page.top - offset.y
    return Rect(left + view.left, top + view.top, left + view.right, top + view.bottom)
}

private val CopyIcon = lineIcon("copy", "M8.5 8.5H20V20H8.5Z M15.5 8.5V4H4V15.5H8.5")
private const val SETTLED_AFTER = 250L
