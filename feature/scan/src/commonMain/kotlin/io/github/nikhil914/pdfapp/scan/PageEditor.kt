package io.github.nikhil914.pdfapp.scan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.scan.resources.Res
import io.github.nikhil914.pdfapp.scan.resources.adjust
import io.github.nikhil914.pdfapp.scan.resources.back_to_pages
import io.github.nikhil914.pdfapp.scan.resources.brightness
import io.github.nikhil914.pdfapp.scan.resources.contrast
import io.github.nikhil914.pdfapp.scan.resources.corners
import io.github.nikhil914.pdfapp.scan.resources.delete_page
import io.github.nikhil914.pdfapp.scan.resources.filter_auto
import io.github.nikhil914.pdfapp.scan.resources.filter_black_and_white
import io.github.nikhil914.pdfapp.scan.resources.filter_colour
import io.github.nikhil914.pdfapp.scan.resources.filter_faint_text
import io.github.nikhil914.pdfapp.scan.resources.filter_grey
import io.github.nikhil914.pdfapp.scan.resources.filter_original
import io.github.nikhil914.pdfapp.scan.resources.filter_photo
import io.github.nikhil914.pdfapp.scan.resources.next_page
import io.github.nikhil914.pdfapp.scan.resources.page
import io.github.nikhil914.pdfapp.scan.resources.page_of
import io.github.nikhil914.pdfapp.scan.resources.previous_page
import io.github.nikhil914.pdfapp.scan.resources.replace
import io.github.nikhil914.pdfapp.scan.resources.reset
import io.github.nikhil914.pdfapp.scan.resources.retake
import io.github.nikhil914.pdfapp.scan.resources.turn
import io.github.nikhil914.pdfapp.scan.resources.use_on_all_pages
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/** One page, large, with everything that can be done to it. */
@Composable
internal fun PageEditor(store: ScanStore, state: ScanState, index: Int) {
    val page = state.pages[index]
    var cornering by rememberSaveable { mutableStateOf(false) }
    var adjusting by rememberSaveable { mutableStateOf(false) }
    if (cornering) {
        OnBack { cornering = false }
        return CornerEditor(store, page, onCancel = { cornering = false }) {
            store.setSheet(page.id, it)
            cornering = false
        }
    }
    OnBack(adjusting) { adjusting = false }
    // Kept only once a slider is let go, but seen at once.
    var brightness by remember(page.brightness) { mutableFloatStateOf(page.brightness) }
    var contrast by remember(page.contrast) { mutableFloatStateOf(page.contrast) }
    val now = page.copy(brightness = brightness, contrast = contrast)
    Column {
        Row(Modifier.fillMaxWidth().padding(Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
            IconAction(AppIcons.Back, stringResource(Res.string.back_to_pages), { store.show(null) })
            Text(
                stringResource(Res.string.page_of, index + 1, state.pages.size),
                Modifier.weight(1f).padding(horizontal = Space.Small).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            IconAction(AppIcons.ChevronLeft, stringResource(Res.string.previous_page), { store.show(state.pages[index - 1].id) }, enabled = index > 0)
            IconAction(
                AppIcons.ChevronRight,
                stringResource(Res.string.next_page),
                { store.show(state.pages[index + 1].id) },
                enabled = index < state.pages.lastIndex,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(Space.Large, Space.Small), contentAlignment = Alignment.Center) {
            PagePicture(store, now, LARGE_SIDE, description = stringResource(Res.string.page, index + 1))
        }
        if (adjusting) {
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 480.dp).padding(horizontal = Space.Large)) {
                val keep = { store.setAdjustment(page.id, brightness, contrast) }
                AmountSlider(stringResource(Res.string.brightness), brightness, { brightness = it }, keep)
                AmountSlider(stringResource(Res.string.contrast), contrast, { contrast = it }, keep)
            }
        } else {
            Filters(store, now)
        }
        val differs = state.pages.any { !it.looksLike(page) }
        if (adjusting || differs) {
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
                if (adjusting) {
                    TextButton({ store.setAdjustment(page.id, 0f, 0f) }, enabled = page != page.unadjusted) {
                        Text(stringResource(Res.string.reset))
                    }
                }
                if (differs) TextButton({ store.useOnAllPages(page.id) }) { Text(stringResource(Res.string.use_on_all_pages)) }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(Space.XSmall), horizontalArrangement = Arrangement.Center) {
                val button = Modifier.weight(1f, fill = false).widthIn(min = 64.dp)
                ToolButton(AppIcons.Crop, stringResource(Res.string.corners), { cornering = true }, button)
                ToolButton(AppIcons.RotateRight, stringResource(Res.string.turn), { store.turn(page.id) }, button)
                ToolButton(AppIcons.Adjust, stringResource(Res.string.adjust), { adjusting = !adjusting }, button, selected = adjusting)
                ToolButton(
                    if (store.hasCamera) AppIcons.Scan else AppIcons.Pictures,
                    stringResource(if (store.hasCamera) Res.string.retake else Res.string.replace),
                    { store.retake(page.id) },
                    button,
                )
                ToolButton(AppIcons.Delete, stringResource(Res.string.delete_page), { store.delete(page.id) }, button)
            }
        }
    }
}

private val ScanFilter.label
    get() = when (this) {
        ScanFilter.Auto -> Res.string.filter_auto
        ScanFilter.Colour -> Res.string.filter_colour
        ScanFilter.BlackAndWhite -> Res.string.filter_black_and_white
        ScanFilter.Grey -> Res.string.filter_grey
        ScanFilter.FaintText -> Res.string.filter_faint_text
        ScanFilter.Photo -> Res.string.filter_photo
        ScanFilter.Original -> Res.string.filter_original
    }

/** The choices as small pictures of this very page. */
@Composable
private fun Filters(store: ScanStore, page: ScanPage) {
    // The chosen one is in view from the start, with the one before it.
    val start = with(LocalDensity.current) { (TILE_STEP * (page.filter.ordinal - 1).coerceAtLeast(0)).roundToPx() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.horizontalScroll(rememberScrollState(start)).padding(Space.Large, Space.Small).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            for (filter in ScanFilter.entries) {
                val selected = filter == page.filter
                Column(
                    Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(selected, role = Role.RadioButton) { store.setFilter(page.id, filter) }
                        .padding(Space.XSmall),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.XSmall),
                ) {
                    val border = if (selected) 2.dp to MaterialTheme.colorScheme.primary else 1.dp to MaterialTheme.colorScheme.outlineVariant
                    Surface(
                        Modifier.size(72.dp, 64.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(border.first, border.second),
                    ) {
                        Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) { PagePicture(store, page.copy(filter = filter), SMALL_SIDE) }
                    }
                    Text(
                        stringResource(filter.label),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/** One end of the slider takes away, the other adds, and the middle leaves everything as it is. */
@Composable
private fun AmountSlider(label: String, value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val percent = (value * 100).roundToInt()
    val shown = if (percent > 0) "+$percent" else "$percent"
    Column {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(shown, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value,
            // The middle is easy to miss, so what comes close counts.
            { onChange(if (abs(it) < 0.03f) 0f else (it * 100).roundToInt() / 100f) },
            Modifier.semantics {
                contentDescription = label
                stateDescription = shown
            },
            valueRange = -1f..1f,
            onValueChangeFinished = onDone,
        )
    }
}

/** From one choice to the next. */
private val TILE_STEP = 88.dp
private const val LARGE_SIDE = 1600
private const val SMALL_SIDE = 200
