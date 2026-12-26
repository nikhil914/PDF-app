package io.github.nikhil914.pdfapp.library

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.colors

internal enum class Scene { Reading, MarkingUp, Private }

/** Drawn in code on a 240 by 240 grid, so that it is sharp at any size and follows the theme. */
@Composable
internal fun Illustration(scene: Scene, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val family = when (scene) {
        Scene.Reading -> ToolFamily.MarkUp
        Scene.MarkingUp -> ToolFamily.Sign
        Scene.Private -> ToolFamily.Organize
    }
    val backdrop = family.colors
    val highlight = ToolFamily.MarkUp.colors.container
    val ink = Ink(scheme.surfaceContainerHigh, scheme.outline, scheme.outlineVariant, scheme.primary)
    Canvas(modifier) {
        scale(size.minDimension / GRID, Offset.Zero) {
            drawCircle(backdrop.container, 112f, Offset(120f, 120f))
            when (scene) {
                Scene.Reading -> reading(ink, backdrop.content)
                Scene.MarkingUp -> markingUp(ink, highlight, backdrop.content)
                Scene.Private -> onItsOwn(ink, backdrop.content)
            }
        }
    }
}

private class Ink(val paper: Color, val edge: Color, val text: Color, val accent: Color)

private fun DrawScope.sheet(ink: Ink, left: Float, top: Float, width: Float, height: Float) {
    drawRoundRect(ink.paper, Offset(left, top), Size(width, height), CornerRadius(10f))
    drawRoundRect(ink.edge, Offset(left, top), Size(width, height), CornerRadius(10f), Stroke(2.5f))
}

private fun DrawScope.textLine(color: Color, x: Float, y: Float, length: Float, width: Float = 6f) =
    drawLine(color, Offset(x, y), Offset(x + length, y), width, StrokeCap.Round)

private fun DrawScope.drawing(data: String, color: Color, width: Float) =
    drawPath(PathParser().parsePathString(data).toPath(), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

private fun DrawScope.reading(ink: Ink, shade: Color) {
    rotate(-7f, Offset(120f, 120f)) { sheet(ink, 66f, 52f, 100f, 136f) }
    sheet(ink, 78f, 50f, 104f, 142f)
    textLine(shade, 94f, 78f, 40f, 8f)
    for ((index, length) in listOf(70f, 64f, 70f, 52f, 68f, 44f).withIndex()) textLine(ink.text, 94f, 98f + index * 14f, length)
    val ribbon = Path().apply {
        moveTo(150f, 44f)
        lineTo(168f, 44f)
        lineTo(168f, 86f)
        lineTo(159f, 78f)
        lineTo(150f, 86f)
        close()
    }
    drawPath(ribbon, ink.accent)
}

private fun DrawScope.markingUp(ink: Ink, highlight: Color, shade: Color) {
    sheet(ink, 62f, 46f, 116f, 148f)
    textLine(ink.text, 80f, 74f, 78f)
    drawLine(highlight, Offset(80f, 92f), Offset(150f, 92f), 15f, StrokeCap.Round)
    textLine(shade, 80f, 92f, 70f)
    textLine(ink.text, 80f, 110f, 78f)
    textLine(ink.text, 80f, 128f, 50f)
    drawing("M82 168C88 146 98 134 103 142C107 150 94 166 100 168C106 170 112 150 118 154C124 158 116 168 124 168C131 168 136 160 150 160", shade, 4f)
    rotate(40f, Offset(172f, 142f)) {
        drawRoundRect(ink.accent, Offset(164f, 92f), Size(17f, 62f), CornerRadius(5f))
        val tip = Path().apply {
            moveTo(164f, 154f)
            lineTo(181f, 154f)
            lineTo(172.5f, 172f)
            close()
        }
        drawPath(tip, shade)
    }
}

private fun DrawScope.onItsOwn(ink: Ink, shade: Color) {
    sheet(ink, 58f, 66f, 124f, 90f)
    textLine(ink.text, 76f, 90f, 62f)
    textLine(ink.text, 76f, 106f, 48f)
    textLine(ink.text, 76f, 122f, 56f)
    drawLine(ink.edge, Offset(44f, 168f), Offset(196f, 168f), 7f, StrokeCap.Round)
    val shield = PathParser().parsePathString("M164 98L192 108V130C192 150 180 162 164 168C148 162 136 150 136 130V108Z").toPath()
    drawPath(shield, ink.accent)
    drawing("M152 134L161 143L177 124", ink.paper, 6f)
    drawCircle(shade, 4f, Offset(120f, 168f))
}

private const val GRID = 240f
