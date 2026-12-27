package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.cover_alone
import io.github.nikhil914.pdfapp.reader.resources.fit_page
import io.github.nikhil914.pdfapp.reader.resources.fit_width
import io.github.nikhil914.pdfapp.reader.resources.layout
import io.github.nikhil914.pdfapp.reader.resources.layout_scroll
import io.github.nikhil914.pdfapp.reader.resources.layout_sideways
import io.github.nikhil914.pdfapp.reader.resources.layout_single
import io.github.nikhil914.pdfapp.reader.resources.layout_spread
import io.github.nikhil914.pdfapp.reader.resources.mode_dark
import io.github.nikhil914.pdfapp.reader.resources.mode_dark_pictures
import io.github.nikhil914.pdfapp.reader.resources.mode_light
import io.github.nikhil914.pdfapp.reader.resources.mode_sepia
import io.github.nikhil914.pdfapp.reader.resources.page_colour
import io.github.nikhil914.pdfapp.reader.resources.right_to_left
import io.github.nikhil914.pdfapp.reader.resources.size
import io.github.nikhil914.pdfapp.reader.resources.zoom_in
import io.github.nikhil914.pdfapp.reader.resources.zoom_out
import io.github.nikhil914.pdfapp.reader.resources.zoom_percent
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** How the pages look: their colour, how they are laid out and how large they are. */
@Composable
internal fun DisplayOptions(session: ReaderSession, state: ReaderState) {
    val viewport = session.viewport
    val dispatch = session.store::dispatch
    val layout = state.layout
    Column(verticalArrangement = Arrangement.spacedBy(Space.Small)) {
        Heading(Res.string.page_colour)
        Choices {
            for (mode in ReadingMode.entries) {
                val colors = colorsFor(mode)
                PictureChoice(stringResource(mode.label), state.readingMode == mode, { dispatch(ReaderAction.SetReadingMode(mode)) }) {
                    drawRect(colors.desk)
                    page(Offset(size.width * 0.22f, size.height * 0.14f), Size(size.width * 0.56f, size.height), mode)
                }
            }
        }
        Heading(Res.string.layout)
        Choices {
            for (mode in LayoutMode.entries) {
                val desk = MaterialTheme.colorScheme.surfaceVariant
                PictureChoice(stringResource(mode.label), layout.mode == mode, { dispatch(ReaderAction.SetLayout(layout.copy(mode = mode))) }) {
                    drawRect(desk)
                    layoutPicture(mode)
                }
            }
        }
        if (layout.mode == LayoutMode.Spread) {
            Toggle(Res.string.cover_alone, layout.coverAlone) { dispatch(ReaderAction.SetLayout(layout.copy(coverAlone = it))) }
        }
        Toggle(Res.string.right_to_left, layout.rightToLeft) { dispatch(ReaderAction.SetLayout(layout.copy(rightToLeft = it))) }
        Heading(Res.string.size)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(AppIcons.FitWidth, stringResource(Res.string.fit_width), { viewport.fitTo(FitMode.Width) }, selected = viewport.fit == FitMode.Width)
            ToolButton(AppIcons.FitPage, stringResource(Res.string.fit_page), { viewport.fitTo(FitMode.Page) }, selected = viewport.fit == FitMode.Page)
            Spacer(Modifier.weight(1f))
            ZoomSteps(viewport)
        }
    }
}

@Composable
internal fun RowScope.ZoomSteps(viewport: Viewport) {
    IconAction(AppIcons.ZoomOut, stringResource(Res.string.zoom_out), viewport::zoomOut)
    Text(
        stringResource(Res.string.zoom_percent, (viewport.zoom * 100).roundToInt()),
        Modifier.widthIn(min = 44.dp).align(Alignment.CenterVertically),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelLarge,
    )
    IconAction(AppIcons.ZoomIn, stringResource(Res.string.zoom_in), viewport::zoomIn)
}

@Composable
private fun Heading(text: StringResource) = Text(
    stringResource(text),
    Modifier.padding(top = Space.Small).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun Choices(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.Small), content = content)

@Composable
private fun RowScope.PictureChoice(label: String, selected: Boolean, onClick: () -> Unit, draw: DrawScope.() -> Unit) {
    val shape = MaterialTheme.shapes.small
    Column(
        Modifier.weight(1f).clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.XSmall),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            val edge = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Canvas(Modifier.fillMaxWidth().height(68.dp).clip(shape).border(if (selected) 2.dp else 1.dp, edge, shape), onDraw = draw)
            if (selected) {
                Box(Modifier.padding(Space.XSmall).size(20.dp), contentAlignment = Alignment.Center) {
                    val badge = MaterialTheme.colorScheme.primary
                    Canvas(Modifier.size(20.dp)) { drawCircle(badge) }
                    Icon(AppIcons.Check, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Text(label, minLines = 2, maxLines = 2, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Toggle(text: StringResource, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = TouchTarget).toggleable(checked, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Switch(checked, onCheckedChange = null)
}

/** A small page with a heading, a picture and some lines, in the colours of [mode]. */
private fun DrawScope.page(corner: Offset, extent: Size, mode: ReadingMode) {
    val inverted = mode == ReadingMode.Dark || mode == ReadingMode.SmartInvert
    val ink = if (inverted) Color(0xFFB8B8B8) else Color(0xFF6B6460)
    drawRect(colorsFor(mode).paper, corner, extent)
    val left = corner.x + extent.width * 0.14f
    val width = extent.width * 0.72f
    fun line(y: Float, share: Float) =
        drawRoundRect(ink, Offset(left, corner.y + y), Size(width * share, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
    line(8.dp.toPx(), 0.6f)
    drawRect(if (mode == ReadingMode.Dark) Color(0xFF9C6A5C) else Color(0xFF4F9AA8), Offset(left, corner.y + 14.dp.toPx()), Size(width, 16.dp.toPx()))
    for (row in 0..3) line((35 + row * 6).dp.toPx(), if (row == 3) 0.5f else 1f)
}

private fun DrawScope.layoutPicture(mode: LayoutMode) {
    fun sheet(x: Float, y: Float, width: Float, height: Float) =
        page(Offset(size.width * x, size.height * y), Size(size.width * width, size.height * height), ReadingMode.Light)
    when (mode) {
        LayoutMode.Continuous -> {
            sheet(0.25f, -0.2f, 0.5f, 0.55f)
            sheet(0.25f, 0.45f, 0.5f, 0.8f)
        }
        LayoutMode.SinglePage -> sheet(0.25f, 0.1f, 0.5f, 0.8f)
        LayoutMode.Spread -> {
            sheet(0.1f, 0.15f, 0.39f, 0.7f)
            sheet(0.51f, 0.15f, 0.39f, 0.7f)
        }
        LayoutMode.Horizontal -> {
            sheet(-0.3f, 0.15f, 0.45f, 0.7f)
            sheet(0.24f, 0.15f, 0.52f, 0.7f)
            sheet(0.85f, 0.15f, 0.45f, 0.7f)
        }
    }
}

private val LayoutMode.label: StringResource
    get() = when (this) {
        LayoutMode.Continuous -> Res.string.layout_scroll
        LayoutMode.SinglePage -> Res.string.layout_single
        LayoutMode.Spread -> Res.string.layout_spread
        LayoutMode.Horizontal -> Res.string.layout_sideways
    }

private val ReadingMode.label: StringResource
    get() = when (this) {
        ReadingMode.Light -> Res.string.mode_light
        ReadingMode.Sepia -> Res.string.mode_sepia
        ReadingMode.Dark -> Res.string.mode_dark
        ReadingMode.SmartInvert -> Res.string.mode_dark_pictures
    }
