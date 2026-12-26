package io.github.nikhil914.pdfapp.organizer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PlannedPage
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.reader.PageImages
import kotlin.math.roundToInt

/** Small pictures of the pages of every file in use. */
internal class Thumbnails(private val images: Map<SourceId, PageImages>) {
    /** Loads the pages in [visible] and drops queued work for the rest. */
    fun show(visible: List<PlannedPage>) {
        val wanted = visible.mapNotNull { it.place }.groupBy({ it.first }, { it.second })
        for ((source, pages) in images) pages.showThumbnails(wanted[source].orEmpty())
    }

    /** Reading this while drawing draws again once the picture arrives. */
    fun of(page: PlannedPage): ImageBitmap? {
        val (source, index) = page.place ?: return null
        val pages = images[source] ?: return null
        pages.revision
        return pages.preview(index)
    }

    private val PlannedPage.place: Pair<SourceId, Int>?
        get() = when (val origin = origin) {
            is PageOrigin.FromFile -> origin.source to origin.index
            is PageOrigin.Picture -> origin.source to 0
            is PageOrigin.Blank -> null
        }
}

@Composable
internal fun rememberThumbnails(sources: Map<SourceId, PdfDocumentHandle>): Thumbnails {
    val scope = rememberCoroutineScope()
    val images = remember { HashMap<SourceId, PageImages>() }
    val thumbnails = remember(sources) {
        for ((id, document) in sources) if (id !in images) images[id] = PageImages(document, scope, CACHE_BYTES)
        Thumbnails(images.toMap())
    }
    val latest by rememberUpdatedState(thumbnails)
    DisposableEffect(Unit) { onDispose { latest.show(emptyList()) } }
    return thumbnails
}

/** A page as it will look, with its turn and crop applied. */
@Composable
internal fun PageThumbnail(page: PlannedPage, thumbnails: Thumbnails, modifier: Modifier = Modifier) {
    val size = page.displaySize
    Canvas(modifier.aspectRatio((size.width / size.height).coerceIn(0.1f, 10f)).background(Color.White)) {
        drawPage(page, thumbnails.of(page))
    }
}

/** The uncropped page as turned, for choosing a crop. */
@Composable
internal fun UncroppedPage(page: PlannedPage, thumbnails: Thumbnails, modifier: Modifier = Modifier) {
    val whole = page.copy(crop = PageMargins())
    LaunchedEffect(page.id) { thumbnails.show(listOf(page)) }
    PageThumbnail(whole, thumbnails, modifier)
}

private fun DrawScope.drawPage(page: PlannedPage, image: ImageBitmap?) {
    val shown = page.displaySize
    val scale = size.width / shown.width
    val turned = page.quarterTurns % 2 != 0
    val width = page.size.width * scale
    val height = page.size.height * scale
    val crop = page.crop.turned(page.quarterTurns)
    // Centre of the whole page once turned, measured from the corner of the visible part.
    val centre = Offset(
        (if (turned) height else width) / 2 - crop.left * scale,
        (if (turned) width else height) / 2 - crop.top * scale,
    )
    clipRect {
        withTransform({
            translate(centre.x, centre.y)
            rotate(90f * page.quarterTurns, Offset.Zero)
            translate(-width / 2, -height / 2)
        }) {
            when (val origin = page.origin) {
                is PageOrigin.Blank -> drawPattern(origin.pattern, width, height, scale)
                else -> if (image != null) {
                    drawImage(
                        image,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawPattern(pattern: PagePattern, width: Float, height: Float, scale: Float) {
    if (pattern == PagePattern.Blank) return
    val step = (if (pattern == PagePattern.Lined) 24f else 18f) * scale
    if (step < 1f) return
    var y = step
    while (y < height) {
        drawLine(PATTERN_COLOR, Offset(0f, y), Offset(width, y))
        y += step
    }
    if (pattern != PagePattern.Grid) return
    var x = step
    while (x < width) {
        drawLine(PATTERN_COLOR, Offset(x, 0f), Offset(x, height))
        x += step
    }
}

private val PATTERN_COLOR = Color(0xFFBFCCDB)
private const val CACHE_BYTES = 96L shl 20
