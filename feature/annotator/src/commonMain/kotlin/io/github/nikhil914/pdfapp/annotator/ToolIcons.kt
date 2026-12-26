package io.github.nikhil914.pdfapp.annotator

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.lineIcon
import io.github.nikhil914.pdfapp.editing.tools.Tool

/** Line icons on a 24 by 24 grid. */
internal object ToolIcons {
    val Undo = AppIcons.Undo
    val Redo = AppIcons.Redo
    val Delete = AppIcons.Delete
    val Comment = lineIcon("comment", "M4 5H20V16H12L8 20V16H4Z M8 9H16 M8 12H13")
    val Pointer = lineIcon("pointer", "M6 3L18 12L12.5 13L16 20L13.5 21L10 14L6 18Z")

    private val byTool = mapOf(
        Tool.Highlight to lineIcon("highlight", "M7 17L12 4L17 17 M9 12.5H15 M4 21H20", heavy = "M4 21H20"),
        Tool.Underline to lineIcon("underline", "M7 4V11a5 5 0 0 0 10 0V4 M5 20H19"),
        Tool.Squiggly to lineIcon("squiggly", "M7 3V10a5 5 0 0 0 10 0V3 M4 20q2 -3 4 0t4 0t4 0t4 0"),
        Tool.StrikeOut to lineIcon("strikeout", "M17 7a5 3.5 0 0 0 -10 0.5c0 2 2 3 5 4.5c3 1.5 5 2.5 5 4.5a5 3.5 0 0 1 -10 0.5 M4 12H20"),
        Tool.Pen to lineIcon("pen", "M4 20L5 15L16 4L20 8L9 19Z M13.5 6.5L17.5 10.5"),
        Tool.Brush to lineIcon("brush", "M9 11L15 4L20 9L13 15Z M9 11L7 15L9 17L13 15 M4 20H10"),
        Tool.Eraser to lineIcon("eraser", "M8 19L3.5 14.5L14 4L20 10L11 19Z M9 9L15 15 M8 19H20"),
        Tool.Line to lineIcon("line", "M5 19L19 5"),
        Tool.Arrow to lineIcon("arrow", "M5 19L19 5 M10 5H19V14"),
        Tool.Rectangle to lineIcon("rectangle", "M4 6H20V18H4Z"),
        Tool.Ellipse to lineIcon("ellipse", "M3 12a9 6.5 0 1 0 18 0a9 6.5 0 1 0 -18 0"),
        Tool.Cloud to lineIcon("cloud", "M7 18a4 4 0 0 1 -1 -7.5a5.5 5.5 0 0 1 10.5 -1.5a4.5 4.5 0 0 1 0.5 9Z"),
        Tool.Text to lineIcon("text", "M4 4H20V20H4Z M8 9V8H16V9 M12 8V16 M10.5 16H13.5"),
        Tool.Callout to lineIcon("callout", "M9 4H21V13H9Z M9 9H6L3 20 M3 15.5V20L7 18 M12 8.5H18"),
        Tool.Note to lineIcon("note", "M5 4H19V14L14 20H5Z M14 20V14H19 M8 8.5H16 M8 12H12"),
        Tool.Stamp to lineIcon("stamp", "M9 14C10.5 11 8 9 8 7a4 4 0 0 1 8 0c0 2 -2.5 4 -1 7 M5 14H19V18H5Z M5 21H19"),
    )

    operator fun get(tool: Tool): ImageVector = byTool.getValue(tool)
}
