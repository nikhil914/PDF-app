package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * An icon drawn with lines on a 24 by 24 grid.
 *
 * @param heavy lines drawn thicker, on top of [lines]
 * @param solid areas that are filled
 * @param mirrored turns around where text runs from right to left
 */
fun lineIcon(name: String, lines: String, heavy: String? = null, solid: String? = null, mirrored: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored).apply {
        val ink = SolidColor(Color.Black)
        fun line(data: String, width: Float) = addPath(
            PathParser().parsePathString(data).toNodes(),
            stroke = ink,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        solid?.let { addPath(PathParser().parsePathString(it).toNodes(), fill = ink) }
        line(lines, 1.8f)
        heavy?.let { line(it, 4f) }
    }.build()

/** Every icon of the app outside the drawing tools, in one hand. */
object AppIcons {
    // Moving around
    val Back = lineIcon("back", "M19 12H5 M11 5.5L4.5 12L11 18.5", mirrored = true)
    val Close = lineIcon("close", "M6 6L18 18 M18 6L6 18")
    val Home = lineIcon("home", "M4 11L12 4.5L20 11 M6 9.5V19.5H18V9.5 M10 19.5V14H14V19.5")
    val Search = lineIcon("search", "M4.5 10.5a6 6 0 1 0 12 0a6 6 0 1 0 -12 0 M15 15L20 20")
    val More = lineIcon("more", DOTS, heavy = DOTS)
    val Contents = lineIcon("contents", "M9 6.5H20 M9 12H20 M9 17.5H20 M4.5 6.5H4.6 M4.5 12H4.6 M4.5 17.5H4.6", mirrored = true)
    val ChevronUp = lineIcon("chevron-up", "M6 14.5L12 8.5L18 14.5")
    val ChevronDown = lineIcon("chevron-down", "M6 9.5L12 15.5L18 9.5")
    val ChevronLeft = lineIcon("chevron-left", "M14.5 6L8.5 12L14.5 18", mirrored = true)
    val ChevronRight = lineIcon("chevron-right", "M9.5 6L15.5 12L9.5 18", mirrored = true)

    // Files
    val Document = lineIcon("document", "M6 3.5H14L18.5 8V20.5H6Z M14 3.5V8H18.5 M9 12.5H15.5 M9 16H13.5")
    val OpenFile = lineIcon("open-file", "M4 19V5.5H9.5L11.5 8H18.5V10.5 M4 19L6.5 10.5H21L18.5 19Z")
    val Add = lineIcon("add", "M12 5V19 M5 12H19")
    val Minus = lineIcon("minus", "M5 12H19")
    val Save = lineIcon("save", "M12 4V14.5 M7.5 10L12 14.5L16.5 10 M4.5 15.5V19.5H19.5V15.5")
    val Share = lineIcon("share", "M12 15V4 M7.5 8.5L12 4L16.5 8.5 M7 12H5V20H19V12H17")
    val Print = lineIcon("print", "M7.5 9V4H16.5V9 M7.5 16.5H4.5V9H19.5V16.5H16.5 M7.5 14H16.5V20H7.5Z")
    val Star = lineIcon("star", STAR)
    val StarFilled = lineIcon("star-filled", STAR, solid = STAR)
    val Bookmark = lineIcon("bookmark", BOOKMARK)
    val BookmarkFilled = lineIcon("bookmark-filled", BOOKMARK, solid = BOOKMARK)
    val Delete = lineIcon("delete", "M4 7H20 M9 7V4H15V7 M6 7L7 20H17L18 7 M10 11V16 M14 11V16")
    val Sort = lineIcon("sort", "M7.5 5V19 M4 15.5L7.5 19L11 15.5 M16.5 19V5 M13 8.5L16.5 5L20 8.5")
    val Grid = lineIcon("grid", "M4.5 4.5H10V10H4.5Z M14 4.5H19.5V10H14Z M4.5 14H10V19.5H4.5Z M14 14H19.5V19.5H14Z")
    val List = lineIcon("list", "M4.5 5H9V9.5H4.5Z M4.5 14.5H9V19H4.5Z M12.5 6H20 M12.5 9H17 M12.5 15.5H20 M12.5 18.5H17", mirrored = true)

    // What can be done with a document
    val MarkUp = lineIcon("mark-up", "M5 16L14.5 5.5L18.5 9L9 19.5L4.5 20Z M12 8.3L16 11.8 M14 20.5H20.5")
    val Sign = lineIcon("sign", "M4 16.5C6 9 8.5 4.5 10.5 5.5C12.5 6.5 8 14.5 9 16C10 17.5 12 11.5 13.5 12.5C15 13.5 13.5 16 15 16.2C16.5 16.4 17.5 14.5 20 14 M4 20.5H20")
    val Scan = lineIcon("scan", "M4 8.5V4H8.5 M15.5 4H20V8.5 M20 15.5V20H15.5 M8.5 20H4V15.5 M8 7.5H16V16.5H8Z M10.3 10.5H13.7 M10.3 13.5H13.7")
    val Combine = lineIcon("combine", "M4 4H10V10H4Z M4 14H10V20H4Z M10 7H14V17H10 M14 12H20.5 M17.5 9L20.5 12L17.5 15", mirrored = true)
    val Pictures = lineIcon("pictures", "M4 5H20V19H4Z M4 16L9 11L13 15 M12 14L15 11.5L20 16 M15.2 8.5H15.3")
    val Pages = lineIcon("pages", "M8 3.5H20V16.5H8Z M16 16.5V20.5H4V7.5H8")
    val Organize = lineIcon("organize", "M3.5 4.5H10V13H3.5Z M14 4.5H20.5V13H14Z M5 18H19 M7.5 15.8L5 18L7.5 20.2 M16.5 15.8L19 18L16.5 20.2")
    val Shrink = lineIcon("shrink", "M20 4L14 10 M14 5.5V10H18.5 M4 20L10 14 M5.5 14H10V18.5 M4 10V4H10 M20 14V20H14")
    val Protect = lineIcon("protect", "M12 3.5L19 6V11.5C19 16 16 19 12 20.5C8 19 5 16 5 11.5V6Z M9 11.8L11.3 14L15 9.8")
    val Lock = lineIcon("lock", "M5.5 10.5H18.5V20H5.5Z M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0V10.5 M12 14.5V16")
    val Redact = lineIcon("redact", "M4 6H20 M4 18H13", solid = "M4 9.5H20V14.5H4Z")
    val Display = lineIcon("display", "M3.5 18L8 6L12.5 18 M5 14H11 M14.5 14.8a2.9 3.1 0 1 0 5.8 0a2.9 3.1 0 1 0 -5.8 0 M20.3 11.5V18")
    val Ask = lineIcon("ask", "M11 4L12.8 9.2L18 11L12.8 12.8L11 18L9.2 12.8L4 11L9.2 9.2Z M18.5 15.5V20.5 M16 18H21")
    val RecognizeText = lineIcon("recognize text", "M4 8V4H8 M16 4H20V8 M20 16V20H16 M8 20H4V16 M8.5 9.5V8.5H15.5V9.5 M12 8.5V15.5 M10.5 15.5H13.5")
    val Settings = lineIcon("settings", "M4 7H12 M17 7H20 M4 17H7 M12 17H20 M12 7a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0 M7 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0")

    // Two documents
    val SideBySide = lineIcon("side-by-side", "M3.5 5H20.5V19H3.5Z M12 5V19")
    val Swap = lineIcon("swap", "M4 8H20 M16.5 4.5L20 8L16.5 11.5 M20 16H4 M7.5 12.5L4 16L7.5 19.5")
    val Link = lineIcon("link", "M10 13.5a4 4 0 0 0 6 0.4L18.8 11a4 4 0 0 0 -5.7 -5.7L11.7 6.7 M14 10.5a4 4 0 0 0 -6 -0.4L5.2 13a4 4 0 0 0 5.7 5.7L12.3 17.3")

    // Reading aloud
    val ReadAloud = lineIcon("read-aloud", "M4 9.5H7.5L12 5.5V18.5L7.5 14.5H4Z M15 9a4.2 4.2 0 0 1 0 6 M17.6 6.4a8 8 0 0 1 0 11.2")
    val Play = lineIcon("play", PLAY, solid = PLAY)
    val Pause = lineIcon("pause", "M9 6.5V17.5 M15 6.5V17.5", heavy = "M9 7V17 M15 7V17")
    val Previous = lineIcon("previous", "M6.5 6.5V17.5 M17.5 6.5L10 12L17.5 17.5Z", mirrored = true)
    val Next = lineIcon("next", "M17.5 6.5V17.5 M6.5 6.5L14 12L6.5 17.5Z", mirrored = true)

    // Pages
    val Undo = lineIcon("undo", "M4 9H14a5.5 5.5 0 0 1 0 11H9 M8 5L4 9L8 13")
    val Redo = lineIcon("redo", "M20 9H10a5.5 5.5 0 0 0 0 11H15 M16 5L20 9L16 13")
    val RotateLeft = lineIcon("rotate-left", "M6 13H16V20.5H6Z M19.5 12.5A7 7 0 0 0 12.5 5.5H10 M12.7 2.8L10 5.5L12.7 8.2 M19.5 12.5V13")
    val RotateRight = lineIcon("rotate-right", "M8 13H18V20.5H8Z M4.5 12.5A7 7 0 0 1 11.5 5.5H14 M11.3 2.8L14 5.5L11.3 8.2 M4.5 12.5V13")
    val Duplicate = lineIcon("duplicate", "M8.5 8.5H20V20H8.5Z M15.5 8.5V4H4V15.5H8.5 M14.25 11.5V17 M11.5 14.25H17")
    val Crop = lineIcon("crop", "M7 3V17H21 M3 7H17V21")
    val Filters = lineIcon("filters", "M7.4 8.6a4.6 4.6 0 1 0 9.2 0a4.6 4.6 0 1 0 -9.2 0 M3.6 15a4.6 4.6 0 1 0 9.2 0a4.6 4.6 0 1 0 -9.2 0 M11.2 15a4.6 4.6 0 1 0 9.2 0a4.6 4.6 0 1 0 -9.2 0")
    val Adjust = lineIcon("adjust", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", solid = "M12 3.5A8.5 8.5 0 0 1 12 20.5Z")
    val Extract = lineIcon("extract", "M13 4H5V20H17V15 M10 12H20.5 M17 8.5L20.5 12L17 15.5")
    val Split = lineIcon("split", "M4.5 4H9V20H4.5 M19.5 4H15V20H19.5 M12 4V6 M12 11V13 M12 18V20")
    val PageText = lineIcon("page text", "M4.5 4.5H19.5V19.5H4.5Z M8.5 9V8H15.5V9 M12 8V16 M10.5 16H13.5")
    val Watermark = lineIcon("watermark", "M12 3.5C9 7.5 6 10.6 6 14a6 6 0 0 0 12 0C18 10.6 15 7.5 12 3.5Z")
    val HeaderFooter = lineIcon("header and footer", "M5.5 3.5H18.5V20.5H5.5Z M8.5 7H15.5 M8.5 17H15.5")
    val LinedPage = lineIcon("lined page", "M5.5 3.5H18.5V20.5H5.5Z M8.5 8H15.5 M8.5 12H15.5 M8.5 16H15.5")
    val GridPage = lineIcon("grid page", "M5.5 3.5H18.5V20.5H5.5Z M5.5 9.2H18.5 M5.5 14.8H18.5 M9.8 3.5V20.5 M14.2 3.5V20.5")
    val BlankPage = lineIcon("blank page", "M5.5 3.5H18.5V20.5H5.5Z")

    // Zoom
    val ZoomIn = lineIcon("zoom-in", "M4.5 10.5a6 6 0 1 0 12 0a6 6 0 1 0 -12 0 M15 15L20 20 M10.5 8V13 M8 10.5H13")
    val ZoomOut = lineIcon("zoom-out", "M4.5 10.5a6 6 0 1 0 12 0a6 6 0 1 0 -12 0 M15 15L20 20 M8 10.5H13")
    val FitWidth = lineIcon("fit-width", "M4 5V19 M20 5V19 M7.5 12H16.5 M10 9.5L7.5 12L10 14.5 M14 9.5L16.5 12L14 14.5")
    val FitPage = lineIcon("fit-page", "M4 9V4H9 M20 9V4H15 M4 15V20H9 M20 15V20H15 M9 8.5H15V15.5H9Z")

    // Telling
    val Check = lineIcon("check", "M5 12.5L10 17.5L19 7")
    val Info = lineIcon("info", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0 M12 11.5V16.5 M12 8H12.05")
    val Warning = lineIcon("warning", "M12 4L21 19.5H3Z M12 10V14.5 M12 17H12.05")
    val Done = lineIcon("done", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0 M8.2 12.3L11 15L15.8 9.5")
}

private const val STAR = "M12 3.8L14.5 9L20.2 9.7L16 13.6L17.1 19.3L12 16.5L6.9 19.3L8 13.6L3.8 9.7L9.5 9Z"
private const val PLAY = "M8.5 5.5L18.5 12L8.5 18.5Z"
private const val BOOKMARK = "M6.5 4H17.5V20L12 15.8L6.5 20Z"
private const val DOTS = "M12 5.5L12.01 5.5 M12 12L12.01 12 M12 18.5L12.01 18.5"
