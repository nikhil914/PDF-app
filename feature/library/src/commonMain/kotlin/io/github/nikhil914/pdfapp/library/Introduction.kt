package io.github.nikhil914.pdfapp.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.Artwork
import io.github.nikhil914.pdfapp.designsystem.Illustration
import io.github.nikhil914.pdfapp.designsystem.Motion
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.library.resources.Res
import io.github.nikhil914.pdfapp.library.resources.intro_mark_text
import io.github.nikhil914.pdfapp.library.resources.intro_mark_title
import io.github.nikhil914.pdfapp.library.resources.intro_private_text
import io.github.nikhil914.pdfapp.library.resources.intro_private_title
import io.github.nikhil914.pdfapp.library.resources.intro_read_text
import io.github.nikhil914.pdfapp.library.resources.intro_read_title
import io.github.nikhil914.pdfapp.library.resources.intro_step
import io.github.nikhil914.pdfapp.library.resources.next
import io.github.nikhil914.pdfapp.library.resources.open_pdf
import io.github.nikhil914.pdfapp.library.resources.skip
import io.github.nikhil914.pdfapp.library.resources.try_sample
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Panel(val artwork: Artwork, val title: StringResource, val text: StringResource) {
    Read(Artwork.Reading, Res.string.intro_read_title, Res.string.intro_read_text),
    MarkUp(Artwork.Marking, Res.string.intro_mark_title, Res.string.intro_mark_text),
    Private(Artwork.Private, Res.string.intro_private_title, Res.string.intro_private_text),
}

/** Three panels for the first start. The last one leads straight into a document. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Introduction(onDone: () -> Unit, onPick: () -> Unit, onSample: () -> Unit, modifier: Modifier = Modifier) {
    val pager = rememberPagerState { Panel.entries.size }
    val scope = rememberCoroutineScope()
    val slide = Motion.standard<Float>()
    val show = { page: Int -> scope.launch { pager.animateScrollToPage(page, animationSpec = slide) } }
    OnBack(pager.targetPage > 0) { show(pager.targetPage - 1) }
    Column(modifier.fillMaxSize().padding(Space.Large), horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onDone, Modifier.align(Alignment.End)) { Text(stringResource(Res.string.skip)) }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
            PanelContent(Panel.entries[index])
        }
        Dots(pager.currentPage)
        // As tall for one button as for two, so that nothing jumps on the last panel.
        Box(Modifier.heightIn(min = 104.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (pager.currentPage < Panel.entries.lastIndex) {
                Button({ show(pager.currentPage + 1) }) {
                    Text(stringResource(Res.string.next), Modifier.padding(horizontal = Space.XLarge))
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.Medium, Alignment.CenterHorizontally)) {
                    Button({
                        onDone()
                        onPick()
                    }) { Text(stringResource(Res.string.open_pdf)) }
                    OutlinedButton({
                        onDone()
                        onSample()
                    }) { Text(stringResource(Res.string.try_sample)) }
                }
            }
        }
    }
}

/** The picture above the words, or beside them on a screen too low for both. */
@Composable
private fun PanelContent(panel: Panel) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val low = maxHeight < LOW
    val picture = (if (low) maxHeight - Space.Small * 2 else maxHeight - WORDS).coerceIn(96.dp, 240.dp)
    val scrolling = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
    if (low && maxWidth > maxHeight) {
        Row(
            scrolling.padding(Space.Small),
            horizontalArrangement = Arrangement.spacedBy(Space.XLarge, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Illustration(panel.artwork, picture)
            Column(Modifier.widthIn(max = 420.dp).weight(1f, fill = false)) { Words(panel, TextAlign.Start) }
        }
    } else {
        Column(scrolling.padding(Space.Large), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Illustration(panel.artwork, picture, Modifier.padding(bottom = Space.Large))
            Words(panel, TextAlign.Center)
        }
    }
}

@Composable
private fun Words(panel: Panel, align: TextAlign) {
    Text(
        stringResource(panel.title),
        Modifier.padding(top = Space.Small).semantics { heading() },
        textAlign = align,
        style = MaterialTheme.typography.headlineMedium,
    )
    Text(
        stringResource(panel.text),
        Modifier.padding(top = Space.Small).widthIn(max = 420.dp),
        textAlign = align,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Below this the picture and the words do not fit above each other. */
private val LOW = 300.dp

/** What the words and the space around them need on a narrow phone. */
private val WORDS = 230.dp

@Composable
private fun Dots(current: Int) {
    val step = stringResource(Res.string.intro_step, current + 1, Panel.entries.size)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = step },
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        for (index in Panel.entries.indices) {
            val color = if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(if (index == current) 20.dp else 8.dp, 8.dp).background(color, CircleShape))
        }
    }
}
