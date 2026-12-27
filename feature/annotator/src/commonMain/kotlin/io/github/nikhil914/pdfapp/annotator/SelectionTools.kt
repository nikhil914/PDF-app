package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.add_note
import io.github.nikhil914.pdfapp.annotator.resources.highlight_blue
import io.github.nikhil914.pdfapp.annotator.resources.highlight_green
import io.github.nikhil914.pdfapp.annotator.resources.highlight_pink
import io.github.nikhil914.pdfapp.annotator.resources.highlight_yellow
import io.github.nikhil914.pdfapp.annotator.resources.underline
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.MarkupKind
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.editing.tools.Tool
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Marks the selected text with one press. For the bar beside it. */
@Composable
fun SelectionTools(annotator: Annotator) {
    val scope = rememberCoroutineScope()
    for ((color, name) in HIGHLIGHTS) {
        val label = stringResource(name)
        Box(
            Modifier
                .size(TouchTarget)
                .clip(CircleShape)
                .clickable(role = Role.Button) { scope.launch { annotator.highlightSelection(color) } }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .background(Color(color.red, color.green, color.blue), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
        }
    }
    IconAction(ToolIcons[Tool.Underline], stringResource(Res.string.underline), { scope.launch { annotator.markSelection(MarkupKind.Underline) } })
    IconAction(ToolIcons[Tool.Note], stringResource(Res.string.add_note), { scope.launch { annotator.noteOnSelection() } })
}

private val HIGHLIGHTS = listOf(
    PdfColor(0xFFE24A) to Res.string.highlight_yellow,
    PdfColor(0x9BE37A) to Res.string.highlight_green,
    PdfColor(0x7CC4FF) to Res.string.highlight_blue,
    PdfColor(0xFF8FB8) to Res.string.highlight_pink,
)
