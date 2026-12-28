package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.AnnotationDrawing
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.Helvetica
import io.github.nikhil914.pdfapp.domain.Mark
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PathStep
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.drawing
import io.github.nikhil914.pdfapp.domain.frame
import io.github.nikhil914.pdfapp.editing.tools.grips
import io.github.nikhil914.pdfapp.editing.tools.overlay
import kotlin.math.roundToInt

/** An annotation ready to draw, with its paths in page space so zooming does not rebuild them. */
private class Picture(val drawing: AnnotationDrawing) {
    val paths: List<Path?> = drawing.marks.map { mark -> (mark as? Mark.Path)?.let { path(it.steps) } }

    private fun path(steps: List<PathStep>) = Path().apply {
        for (step in steps) {
            when (step) {
                is PathStep.Move -> moveTo(step.to.x, step.to.y)
                is PathStep.Line -> lineTo(step.to.x, step.to.y)
                is PathStep.Curve -> cubicTo(
                    step.control1.x, step.control1.y, step.control2.x, step.control2.y, step.to.x, step.to.y,
                )
                PathStep.Close -> close()
            }
        }
    }
}

/** Keeps pictures of annotations that did not change since the last frame. */
private class Pictures {
    private var known = emptyMap<PdfAnnotation, Picture?>()

    fun of(items: Map<Int, List<PdfAnnotation>>): Map<PdfAnnotation, Picture?> {
        known = items.values.flatten().associateWith { item -> known[item] ?: item.drawing()?.let(::Picture) }
        return known
    }
}

/** The annotations drawn over the pages, and with [dialogs] the ones that belong to them. */
@Composable
fun AnnotationOverlay(annotator: Annotator, modifier: Modifier = Modifier, dialogs: Boolean = true) {
    AnnotationLayer(annotator, modifier)
    if (dialogs) AnnotationDialogs(annotator)
}

/** Draws what the open file does not show yet, and the frame around the selected annotation. */
@Composable
private fun AnnotationLayer(annotator: Annotator, modifier: Modifier = Modifier) {
    val editing by annotator.editor.state.collectAsState()
    val tools by annotator.tools.state.collectAsState()
    val reading by annotator.reader.store.state.collectAsState()
    val overlay = remember(editing, tools) { overlay(editing, tools) }
    val cache = remember(annotator) { Pictures() }
    val pictures = remember(overlay.items) { cache.of(overlay.items) }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val viewport = annotator.reader.viewport

    LaunchedEffect(annotator, overlay.hidden) { annotator.reader.hideAnnotations(overlay.hidden) }

    Canvas(modifier.clipToBounds()) {
        for (placement in viewport.layout.visible(viewport.visibleRect)) {
            val geometry = reading.content[placement.page]?.geometry ?: continue
            // Rounded as the page bitmap is, so marks sit exactly on their text.
            val corner = Offset(
                (placement.rect.left - viewport.offset.x).roundToInt().toFloat(),
                (placement.rect.top - viewport.offset.y).roundToInt().toFloat(),
            )
            val paper = Size(placement.rect.width.roundToInt().toFloat(), placement.rect.height.roundToInt().toFloat())
            val mapper = CoordinateMapper(geometry, paper.width / geometry.displaySize.width)
            clipRect(corner.x, corner.y, corner.x + paper.width, corner.y + paper.height) {
                for (item in overlay.items[placement.page].orEmpty()) {
                    pictures[item]?.let { draw(it, geometry, mapper, corner, reading.readingMode, measurer) }
                }
            }
            val selected = tools.selected?.let { id ->
                if (id in tools.changing) tools.changing[id] else editing.annotations[id]
            }
            if (selected?.page == placement.page) drawFrame(selected, mapper, corner)
        }
    }
}

private fun DrawScope.draw(
    picture: Picture,
    geometry: PageGeometry,
    mapper: CoordinateMapper,
    corner: Offset,
    mode: ReadingMode,
    measurer: TextMeasurer,
) {
    val drawing = picture.drawing
    val inverted = mode == ReadingMode.Dark || mode == ReadingMode.SmartInvert
    // Tinting white paper is multiplying; on inverted paper the same thing is screening with the inverse.
    val blend = if (!drawing.multiply) BlendMode.SrcOver else if (inverted) BlendMode.Screen else BlendMode.Multiply
    val origin = mapper.toView(PdfPoint(0f, 0f))
    val right = mapper.toView(PdfPoint(1f, 0f))
    val up = mapper.toView(PdfPoint(0f, 1f))
    val toScreen = Matrix().apply {
        this[0, 0] = right.x - origin.x
        this[0, 1] = right.y - origin.y
        this[1, 0] = up.x - origin.x
        this[1, 1] = up.y - origin.y
        this[3, 0] = origin.x + corner.x
        this[3, 1] = origin.y + corner.y
    }
    for ((index, mark) in drawing.marks.withIndex()) {
        when (mark) {
            is Mark.Path -> {
                val path = picture.paths[index] ?: continue
                withTransform({ transform(toScreen) }) {
                    mark.fill?.let { drawPath(path, it.shown(mode), drawing.opacity, blendMode = blend) }
                    mark.stroke?.let {
                        val stroke = Stroke(mark.width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        drawPath(path, it.shown(mode), drawing.opacity, stroke, blendMode = blend)
                    }
                }
            }
            is Mark.Text -> drawLine(mark, geometry, mapper, corner, mark.color.shown(mode).copy(alpha = drawing.opacity), measurer)
        }
    }
}

private fun DrawScope.drawLine(
    mark: Mark.Text,
    geometry: PageGeometry,
    mapper: CoordinateMapper,
    corner: Offset,
    color: Color,
    measurer: TextMeasurer,
) {
    val scale = mapper.toView(PdfPoint(0f, 0f)).let { zero ->
        val one = mapper.toView(PdfPoint(1f, 0f))
        kotlin.math.hypot(one.x - zero.x, one.y - zero.y)
    }
    val style = TextStyle(
        fontSize = (mark.size * scale).toSp(),
        fontFamily = FontFamily.SansSerif,
        fontWeight = if (mark.bold) FontWeight.Bold else FontWeight.Normal,
    )
    val line = measurer.measure(mark.text, style, softWrap = false, maxLines = 1)
    // The file is drawn in Helvetica; the font here is close but not as wide.
    val latin = mark.text.all { it.code in 32..255 }
    val stretch = if (latin && line.size.width > 0) Helvetica.width(mark.text, mark.size, mark.bold) * scale / line.size.width else 1f
    val at = mapper.toView(mark.at)
    withTransform({
        translate(corner.x + at.x, corner.y + at.y)
        rotate((geometry.rotation.degrees - mark.turn.degrees).toFloat(), Offset.Zero)
        scale(stretch, 1f, Offset.Zero)
    }) {
        drawText(line, color, Offset(0f, -line.firstBaseline))
    }
}

private fun DrawScope.drawFrame(item: PdfAnnotation, mapper: CoordinateMapper, corner: Offset) {
    val rect = mapper.toView(item.frame)
    val gap = 3.dp.toPx()
    val dash = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    drawRect(
        FRAME,
        corner + Offset(rect.left - gap, rect.top - gap),
        Size(rect.width + gap * 2, rect.height + gap * 2),
        style = dash,
    )
    for ((_, point) in item.grips()) {
        val at = mapper.toView(point)
        val middle = corner + Offset(at.x, at.y)
        drawCircle(Color.White, 6.dp.toPx(), middle)
        drawCircle(FRAME, 6.dp.toPx(), middle, style = Stroke(2.dp.toPx()))
    }
}

/** The colour as the reading mode turns the page around it. */
private fun PdfColor.shown(mode: ReadingMode): Color = when (mode) {
    ReadingMode.Light -> Color(red, green, blue)
    ReadingMode.Sepia -> Color(red * 0.965f, green * 0.922f, blue * 0.835f)
    ReadingMode.Dark -> Color(0.878f - red * 0.776f, 0.878f - green * 0.776f, 0.878f - blue * 0.776f)
    ReadingMode.SmartInvert -> Color(1 - red, 1 - green, 1 - blue)
}

private val FRAME = Color(0xFF2F6FED)
