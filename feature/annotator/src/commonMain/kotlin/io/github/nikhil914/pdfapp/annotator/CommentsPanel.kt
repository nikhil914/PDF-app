package io.github.nikhil914.pdfapp.annotator

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.annotator.resources.Res
import io.github.nikhil914.pdfapp.annotator.resources.comments_on_page
import io.github.nikhil914.pdfapp.annotator.resources.export_as
import io.github.nikhil914.pdfapp.annotator.resources.filter_comments
import io.github.nikhil914.pdfapp.annotator.resources.import_comments
import io.github.nikhil914.pdfapp.annotator.resources.import_export
import io.github.nikhil914.pdfapp.annotator.resources.no_comments
import io.github.nikhil914.pdfapp.annotator.resources.nothing_matches
import io.github.nikhil914.pdfapp.annotator.resources.replies
import io.github.nikhil914.pdfapp.annotator.resources.your_name
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.bounds
import io.github.nikhil914.pdfapp.editing.exchange.label
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Every annotation of the document by page, with a filter, import and export. */
@Composable
fun CommentsPanel(annotator: Annotator, onExport: (CommentFormat, String) -> Unit, onImport: () -> Unit) {
    val editing by annotator.editor.state.collectAsState()
    val tools by annotator.tools.state.collectAsState()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val items = editing.annotations.items
    val names = items.mapNotNull { it.shape.title }.distinct().associateWith { stringResource(it) }
    val shown = remember(items, filter, names) {
        items.filter { it.matches(names[it.shape.title] ?: it.shape.label, filter.trim()) }.sortedWith(compareBy({ it.page }, { -it.bounds.top }))
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(filter, { filter = it }, Modifier.weight(1f), label = { Text(stringResource(Res.string.filter_comments)) }, singleLine = true)
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.import_export)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text(stringResource(Res.string.import_comments)) },
                        enabled = editing.canAnnotate,
                        onClick = {
                            menu = false
                            onImport()
                        },
                    )
                    for (format in CommentFormat.entries) {
                        DropdownMenuItem(
                            { Text(stringResource(Res.string.export_as, stringResource(format.label))) },
                            enabled = items.isNotEmpty(),
                            onClick = {
                                menu = false
                                scope.launch { onExport(format, annotator.export(format)) }
                            },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            tools.settings.author,
            { annotator.tools.change(tools.settings.copy(author = it.replace("\n", " "))) },
            Modifier.fillMaxWidth().padding(16.dp, 8.dp),
            label = { Text(stringResource(Res.string.your_name)) },
            singleLine = true,
        )
        if (shown.isEmpty()) {
            Text(
                stringResource(if (items.isEmpty()) Res.string.no_comments else Res.string.nothing_matches),
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn {
            for ((page, onPage) in shown.groupBy { it.page }) {
                item("page-$page") {
                    Text(stringResource(Res.string.comments_on_page, page + 1), Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), style = MaterialTheme.typography.labelLarge)
                }
                items(onPage, key = { it.id }) { item -> CommentRow(annotator, item, item.id == tools.selected) }
            }
        }
    }
}

private fun PdfAnnotation.matches(name: String, filter: String): Boolean = filter.isEmpty() ||
    (listOf(name, author, contents) + replies.flatMap { listOf(it.author, it.text) }).any { it.contains(filter, ignoreCase = true) }

@Composable
private fun CommentRow(annotator: Annotator, item: PdfAnnotation, selected: Boolean) {
    val words by produceState<String?>(null, item.shape) { value = annotator.markedText(item) }
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Row(
        Modifier.fillMaxWidth().background(background).clickable { annotator.show(item) }.padding(16.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val color = item.style.color
        Box(Modifier.padding(top = 4.dp).size(12.dp).background(Color(color.red, color.green, color.blue), CircleShape))
        Column(Modifier.weight(1f)) {
            Text(item.shape.name(), style = MaterialTheme.typography.labelLarge)
            words?.takeIf { it.isNotBlank() }?.let {
                Text("“${it.replace('\n', ' ')}”", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            if (item.contents.isNotBlank()) {
                Text(item.contents, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            val replies = item.replies.size
            Text(
                byline(annotator, item.author, item.createdAt) + if (replies == 0) "" else " · " + pluralStringResource(Res.plurals.replies, replies, replies),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
