package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.SearchHit
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.all_results
import io.github.nikhil914.pdfapp.reader.resources.back
import io.github.nikhil914.pdfapp.reader.resources.bad_pattern
import io.github.nikhil914.pdfapp.reader.resources.find_in_document
import io.github.nikhil914.pdfapp.reader.resources.match_case
import io.github.nikhil914.pdfapp.reader.resources.next_result
import io.github.nikhil914.pdfapp.reader.resources.no_results
import io.github.nikhil914.pdfapp.reader.resources.page
import io.github.nikhil914.pdfapp.reader.resources.previous_result
import io.github.nikhil914.pdfapp.reader.resources.regex
import io.github.nikhil914.pdfapp.reader.resources.result_of
import io.github.nikhil914.pdfapp.reader.resources.result_of_so_far
import io.github.nikhil914.pdfapp.reader.resources.search_options
import io.github.nikhil914.pdfapp.reader.resources.searching
import io.github.nikhil914.pdfapp.reader.resources.whole_word
import org.jetbrains.compose.resources.stringResource

/** Search in the panel beside the pages. */
@Composable
internal fun SearchPanel(search: SearchState, dispatch: (ReaderAction) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = search.query.text,
            onValueChange = { dispatch(ReaderAction.Search(search.query.copy(text = it))) },
            label = { Text(stringResource(Res.string.find_in_document)) },
            isError = search.invalid,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(Space.Large, Space.XSmall).focusRequester(focus).stepsWithEnter(dispatch),
        )
        SearchChips(search, dispatch)
        Row(Modifier.padding(start = Space.Large, end = Space.XSmall), verticalAlignment = Alignment.CenterVertically) { Steps(search, dispatch) }
        Hits(search, dispatch)
    }
}

/** Search in place of the top bar of a phone. */
@Composable
internal fun SearchBar(
    search: SearchState,
    dispatch: (ReaderAction) -> Unit,
    options: Boolean,
    onOptions: () -> Unit,
    listed: Boolean,
    onList: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
            IconAction(AppIcons.Back, stringResource(Res.string.back), onClose)
            TextField(
                value = search.query.text,
                onValueChange = { dispatch(ReaderAction.Search(search.query.copy(text = it))) },
                placeholder = { Text(stringResource(Res.string.find_in_document), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                isError = search.invalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { dispatch(ReaderAction.StepSearch(true)) }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus).stepsWithEnter(dispatch),
            )
            val lit = MaterialTheme.colorScheme.primary
            val plain = MaterialTheme.colorScheme.onSurface
            IconAction(AppIcons.Settings, stringResource(Res.string.search_options), onOptions, tint = if (options) lit else plain)
        }
        if (options) SearchChips(search, dispatch)
        if (search.query.text.isNotBlank()) {
            Row(Modifier.padding(start = Space.Large, end = Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
                Steps(search, dispatch) {
                    val tint = if (listed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    IconAction(AppIcons.List, stringResource(Res.string.all_results), onList, enabled = search.hits.isNotEmpty(), tint = tint)
                }
            }
        }
    }
}

private fun Modifier.stepsWithEnter(dispatch: (ReaderAction) -> Unit) = onPreviewKeyEvent { event ->
    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
    if (enter && event.type == KeyEventType.KeyDown) dispatch(ReaderAction.StepSearch(!event.isShiftPressed))
    enter
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchChips(search: SearchState, dispatch: (ReaderAction) -> Unit) {
    val query = search.query
    FlowRow(Modifier.padding(horizontal = Space.Large), horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
        FilterChip(query.matchCase, { dispatch(ReaderAction.Search(query.copy(matchCase = !query.matchCase))) }, { Text(stringResource(Res.string.match_case)) })
        FilterChip(query.wholeWord, { dispatch(ReaderAction.Search(query.copy(wholeWord = !query.wholeWord))) }, { Text(stringResource(Res.string.whole_word)) })
        FilterChip(query.regex, { dispatch(ReaderAction.Search(query.copy(regex = !query.regex))) }, { Text(stringResource(Res.string.regex)) })
    }
}

@Composable
private fun RowScope.Steps(search: SearchState, dispatch: (ReaderAction) -> Unit, extra: (@Composable () -> Unit)? = null) {
    Text(
        summary(search),
        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        color = if (search.invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    extra?.invoke()
    IconAction(AppIcons.ChevronUp, stringResource(Res.string.previous_result), { dispatch(ReaderAction.StepSearch(false)) }, enabled = search.hits.isNotEmpty())
    IconAction(AppIcons.ChevronDown, stringResource(Res.string.next_result), { dispatch(ReaderAction.StepSearch(true)) }, enabled = search.hits.isNotEmpty())
}

@Composable
private fun summary(search: SearchState): String = when {
    search.invalid -> stringResource(Res.string.bad_pattern)
    search.query.text.isBlank() -> ""
    search.hits.isEmpty() && search.running -> stringResource(Res.string.searching)
    search.hits.isEmpty() -> stringResource(Res.string.no_results)
    search.running -> stringResource(Res.string.result_of_so_far, search.active + 1, search.hits.size)
    else -> stringResource(Res.string.result_of, search.active + 1, search.hits.size)
}

/** Every place found, with the words around it. */
@Composable
internal fun Hits(search: SearchState, dispatch: (ReaderAction) -> Unit, modifier: Modifier = Modifier, onChosen: () -> Unit = {}) {
    LazyColumn(modifier) {
        itemsIndexed(search.hits) { index, hit ->
            HitRow(hit, index == search.active) {
                dispatch(ReaderAction.SelectHit(index))
                onChosen()
            }
        }
    }
}

@Composable
private fun HitRow(hit: SearchHit, active: Boolean, onClick: () -> Unit) {
    val background = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Column(
        Modifier.fillMaxWidth().background(background).clickable(onClick = onClick).heightIn(min = TouchTarget).padding(Space.Large, Space.Small),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            buildAnnotatedString {
                append(hit.snippet.substring(0, hit.snippetMatch.first))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(hit.snippet.substring(hit.snippetMatch)) }
                append(hit.snippet.substring(hit.snippetMatch.last + 1))
            },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(Res.string.page, hit.page + 1),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
