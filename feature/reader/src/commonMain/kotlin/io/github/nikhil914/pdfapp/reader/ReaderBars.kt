package io.github.nikhil914.pdfapp.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppSheet
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.MenuEntry
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.reader.resources.Res
import io.github.nikhil914.pdfapp.reader.resources.back
import io.github.nikhil914.pdfapp.reader.resources.bookmark_page
import io.github.nikhil914.pdfapp.reader.resources.cancel
import io.github.nikhil914.pdfapp.reader.resources.contents
import io.github.nikhil914.pdfapp.reader.resources.display
import io.github.nikhil914.pdfapp.reader.resources.find
import io.github.nikhil914.pdfapp.reader.resources.go
import io.github.nikhil914.pdfapp.reader.resources.go_to_page
import io.github.nikhil914.pdfapp.reader.resources.go_to_page_menu
import io.github.nikhil914.pdfapp.reader.resources.more
import io.github.nikhil914.pdfapp.reader.resources.page_of
import io.github.nikhil914.pdfapp.reader.resources.page_range
import io.github.nikhil914.pdfapp.reader.resources.page_with_status
import io.github.nikhil914.pdfapp.reader.resources.unbookmark_page
import org.jetbrains.compose.resources.stringResource

/** Name and place of the document, with search and the menu beside them. */
@Composable
internal fun PhoneTopBar(session: ReaderSession, state: ReaderState, slots: ReaderSlots, onBack: (() -> Unit)?) {
    var asking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.XSmall, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack == null) Spacer(Modifier.width(Space.Medium)) else IconAction(AppIcons.Back, stringResource(Res.string.back), onBack)
        Column(
            Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .clickable(onClickLabel = stringResource(Res.string.go_to_page), role = Role.Button) { asking = true }
                .heightIn(min = TouchTarget)
                .padding(horizontal = Space.XSmall),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(
                pageLabel(state, slots.status),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        IconAction(AppIcons.Search, stringResource(Res.string.find), { session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search)) })
        MoreMenu(session, state, slots) { asking = true }
    }
    if (asking) GoToPage(session, state.pageCount) { asking = false }
}

/** The main actions of a phone, in reach of the thumb. */
@Composable
internal fun PhoneBottomBar(session: ReaderSession, state: ReaderState, slots: ReaderSlots) {
    var displaying by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(Space.XSmall), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ContentsButton(session, state, Modifier.weight(1f))
        for (tool in slots.tools) {
            ToolButton(tool.icon, tool.label, tool.onClick, Modifier.weight(1f), tool.selected, tool.enabled, tool.family)
        }
        ToolButton(AppIcons.Display, stringResource(Res.string.display), { displaying = true }, Modifier.weight(1f))
    }
    if (displaying) AppSheet({ displaying = false }, stringResource(Res.string.display)) { DisplayOptions(session, state) }
}

@Composable
private fun ContentsButton(session: ReaderSession, state: ReaderState, modifier: Modifier = Modifier) {
    val open = state.sidebar != null && state.sidebar != SidebarTab.Search
    ToolButton(
        AppIcons.Contents,
        stringResource(Res.string.contents),
        // Without a table of contents the pages themselves are the better start.
        {
            val first = if (state.outline.isEmpty()) SidebarTab.Pages else SidebarTab.Outline
            session.store.dispatch(ReaderAction.ShowSidebar(if (open) null else first))
        },
        modifier,
        selected = open,
    )
}

/** Everything in one row, for tablets and windows. */
@Composable
internal fun WideToolbar(session: ReaderSession, state: ReaderState, slots: ReaderSlots, roomy: Boolean) {
    val viewport = session.viewport
    val dispatch = session.store::dispatch
    var asking by remember { mutableStateOf(false) }
    var displaying by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.Small, vertical = Space.XSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContentsButton(session, state)
        val find = stringResource(Res.string.find)
        Hinted(find) {
            val searching = state.sidebar == SidebarTab.Search
            IconAction(
                AppIcons.Search,
                find,
                { dispatch(ReaderAction.ShowSidebar(if (searching) null else SidebarTab.Search)) },
                tint = if (searching) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        Hinted(stringResource(Res.string.go_to_page)) {
            TextButton({ asking = true }) { Text(pageLabel(state, slots.status.takeIf { roomy }), maxLines = 1) }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.XSmall)) {
            for (tool in slots.tools) {
                ToolButton(tool.icon, tool.label, tool.onClick, selected = tool.selected, enabled = tool.enabled, family = tool.family)
            }
        }
        Spacer(Modifier.weight(1f))
        if (roomy) {
            slots.wideActions?.invoke(this)
            ZoomSteps(viewport)
            val label = bookmarkLabel(state)
            Hinted(label) {
                IconAction(
                    if (state.isBookmarked) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                    label,
                    { dispatch(ReaderAction.ToggleBookmark) },
                    tint = if (state.isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Box {
            ToolButton(AppIcons.Display, stringResource(Res.string.display), { displaying = true }, selected = displaying)
            DropdownMenu(displaying, { displaying = false }) {
                Box(Modifier.width(DISPLAY_WIDTH).padding(Space.Large, Space.XSmall)) { DisplayOptions(session, state) }
            }
        }
        MoreMenu(session, state, slots) { asking = true }
    }
    if (asking) GoToPage(session, state.pageCount) { asking = false }
}

@Composable
private fun pageLabel(state: ReaderState, status: String?) = if (status == null) {
    stringResource(Res.string.page_of, state.currentPage + 1, state.pageCount)
} else {
    stringResource(Res.string.page_with_status, state.currentPage + 1, state.pageCount, status)
}

@Composable
private fun bookmarkLabel(state: ReaderState) =
    stringResource(if (state.isBookmarked) Res.string.unbookmark_page else Res.string.bookmark_page, state.currentPage + 1)

/** Says what an icon without a name does, when the pointer rests on it or it is held. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Hinted(text: String, content: @Composable () -> Unit) = TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
    tooltip = { PlainTooltip { Text(text) } },
    state = rememberTooltipState(),
    content = content,
)

@Composable
private fun MoreMenu(session: ReaderSession, state: ReaderState, slots: ReaderSlots, onAskPage: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val close = { open = false }
    Box {
        IconAction(AppIcons.More, stringResource(Res.string.more), { open = true })
        DropdownMenu(open, close) {
            slots.menu?.let {
                it(close)
                HorizontalDivider()
            }
            MenuEntry(
                bookmarkLabel(state),
                if (state.isBookmarked) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                {
                    session.store.dispatch(ReaderAction.ToggleBookmark)
                    close()
                },
            )
            MenuEntry(
                stringResource(Res.string.go_to_page_menu),
                AppIcons.Document,
                {
                    onAskPage()
                    close()
                },
            )
        }
    }
}

@Composable
private fun GoToPage(session: ReaderSession, pageCount: Int, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val page = text.toIntOrNull()?.takeIf { it in 1..pageCount }
    val submit = {
        if (page != null) {
            session.viewport.goTo(page - 1)
            onDismiss()
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.go_to_page)) },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                label = { Text(stringResource(Res.string.page_range, pageCount)) },
                singleLine = true,
                isError = text.isNotEmpty() && page == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(submit, enabled = page != null) { Text(stringResource(Res.string.go)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

private val DISPLAY_WIDTH = 380.dp
