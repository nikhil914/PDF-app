package io.github.nikhil914.pdfapp.annotator

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.editing.tools.Tool

/** Line icons on a 24 by 24 grid. */
internal object ToolIcons {
    val Undo = icon("undo", "M4 9H14a5.5 5.5 0 0 1 0 11H9 M8 5L4 9L8 13")
    val Redo = icon("redo", "M20 9H10a5.5 5.5 0 0 0 0 11H15 M16 5L20 9L16 13")
    val Delete = icon("delete", "M4 7H20 M9 7V4H15V7 M6 7L7 20H17L18 7 M10 11V16 M14 11V16")
    val Comment = icon("comment", "M4 5H20V16H12L8 20V16H4Z M8 9H16 M8 12H13")
    val Pointer = icon("pointer", "M6 3L18 12L12.5 13L16 20L13.5 21L10 14L6 18Z")

    private val byTool = mapOf(
        Tool.Highlight to icon("highlight", "M7 17L12 4L17 17 M9 12.5H15 M4 21H20", heavy = "M4 21H20"),
        Tool.Underline to icon("underline", "M7 4V11a5 5 0 0 0 10 0V4 M5 20H19"),
        Tool.Squiggly to icon("squiggly", "M7 3V10a5 5 0 0 0 10 0V3 M4 20q2 -3 4 0t4 0t4 0t4 0"),
        Tool.StrikeOut to icon("strikeout", "M17 7a5 3.5 0 0 0 -10 0.5c0 2 2 3 5 4.5c3 1.5 5 2.5 5 4.5a5 3.5 0 0 1 -10 0.5 M4 12H20"),
        Tool.Pen to icon("pen", "M4 20L5 15L16 4L20 8L9 19Z M13.5 6.5L17.5 10.5"),
        Tool.Brush to icon("brush", "M9 11L15 4L20 9L13 15Z M9 11L7 15L9 17L13 15 M4 20H10"),
        Tool.Eraser to icon("eraser", "M8 19L3.5 14.5L14 4L20 10L11 19Z M9 9L15 15 M8 19H20"),
        Tool.Line to icon("line", "M5 19L19 5"),
        Tool.Arrow to icon("arrow", "M5 19L19 5 M10 5H19V14"),
        Tool.Rectangle to icon("rectangle", "M4 6H20V18H4Z"),
        Tool.Ellipse to icon("ellipse", "M3 12a9 6.5 0 1 0 18 0a9 6.5 0 1 0 -18 0"),
        Tool.Cloud to icon("cloud", "M7 18a4 4 0 0 1 -1 -7.5a5.5 5.5 0 0 1 10.5 -1.5a4.5 4.5 0 0 1 0.5 9Z"),
        Tool.Text to icon("text", "M4 4H20V20H4Z M8 9V8H16V9 M12 8V16 M10.5 16H13.5"),
        Tool.Callout to icon("callout", "M9 4H21V13H9Z M9 9H6L3 20 M3 15.5V20L7 18 M12 8.5H18"),
        Tool.Note to icon("note", "M5 4H19V14L14 20H5Z M14 20V14H19 M8 8.5H16 M8 12H12"),
        Tool.Stamp to icon("stamp", "M9 14C10.5 11 8 9 8 7a4 4 0 0 1 8 0c0 2 -2.5 4 -1 7 M5 14H19V18H5Z M5 21H19"),
    )

    operator fun get(tool: Tool): ImageVector = byTool.getValue(tool)

    private fun icon(name: String, lines: String, heavy: String? = null): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            fun line(data: String, width: Float) = addPath(
                PathParser().parsePathString(data).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            line(lines, 1.8f)
            heavy?.let { line(it, 4f) }
        }.build()
}
