package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.domain.CoordinateMapper

/** Something done with the open document, in the bar at the bottom of a phone and in the toolbar elsewhere. */
class ReaderTool(
    val icon: ImageVector,
    val label: String,
    val family: ToolFamily,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Places where editing tools are added to the reader. */
class ReaderSlots(
    val tools: List<ReaderTool> = emptyList(),
    /** Buttons in the toolbar where there is room; the menu must offer the same. */
    val wideActions: (@Composable RowScope.() -> Unit)? = null,
    /** Entries at the top of the menu; the argument closes it. */
    val menu: (@Composable (() -> Unit) -> Unit)? = null,
    /** Said beside the page number, such as that there are changes to save. */
    val status: String? = null,
    /** Takes the place of the title in the bar at the top of a phone while a tool is in use. */
    val modeBar: (@Composable RowScope.() -> Unit)? = null,
    /** What a tool in use offers: instead of the bar at the bottom of a phone, when the argument is true, or below the toolbar. */
    val tray: (@Composable (compact: Boolean) -> Unit)? = null,
    /** A row below the toolbar. */
    val toolRow: (@Composable () -> Unit)? = null,
    /** Keeps the bars of a phone in place while a tool is in use. */
    val holdsBars: Boolean = false,
    /** What can be done with selected text besides copying it. */
    val selectionTools: (@Composable RowScope.() -> Unit)? = null,
    /** False while selecting text is part of a tool, which then needs no buttons beside it. */
    val offersSelection: Boolean = true,
    /** Drawn over the whole canvas; see [ReaderSession.visiblePages]. */
    val overlay: (@Composable BoxScope.() -> Unit)? = null,
    /** Laid over each page on screen and as large as it. The mapper gives positions from the page's corner. */
    val pageOverlay: (@Composable BoxScope.(page: Int, mapper: CoordinateMapper) -> Unit)? = null,
    /** Wraps the canvas, so its pointer input sees events first in the initial pass. */
    val canvasModifier: Modifier = Modifier,
    /** The Comments panel, which has a tab only when this is set. */
    val annotations: (@Composable () -> Unit)? = null,
    /** Stays at the bottom, above the bar of a phone, also while that is away. */
    val footer: (@Composable () -> Unit)? = null,
    /** Shown beside the pages while this is set, or over them on a phone, when the argument is true. */
    val sidePanel: (@Composable (Modifier, coversPages: Boolean) -> Unit)? = null,
)
