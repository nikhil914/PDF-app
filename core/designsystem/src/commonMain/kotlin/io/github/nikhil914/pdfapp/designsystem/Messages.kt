package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class Tone { Info, Success, Warning, Problem }

/** One thing the user should know, across the top of what it is about. */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Info, action: (@Composable () -> Unit)? = null) {
    val colors = when (tone) {
        Tone.Info -> ColorPair(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        Tone.Success -> ToolFamily.Organize.colors
        Tone.Warning -> ToolFamily.MarkUp.colors
        Tone.Problem -> ColorPair(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
    }
    val icon = when (tone) {
        Tone.Info -> AppIcons.Info
        Tone.Success -> AppIcons.Done
        Tone.Warning, Tone.Problem -> AppIcons.Warning
    }
    Row(
        modifier.fillMaxWidth().background(colors.container).padding(Space.Large, Space.Small),
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.content)
        Text(text, Modifier.weight(1f), color = colors.content, style = MaterialTheme.typography.bodyMedium)
        action?.invoke()
    }
}

/** What stands in an empty place: a picture, what it is for, and the next step. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    family: ToolFamily = ToolFamily.MarkUp,
    actions: (@Composable () -> Unit)? = null,
) = EmptyPlace(
    picture = {
        Box(Modifier.size(96.dp).background(family.colors.container, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(44.dp), tint = family.colors.content)
        }
    },
    title,
    text,
    modifier,
    actions,
)

@Composable
fun EmptyState(
    artwork: Artwork,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
) = EmptyPlace({ Illustration(artwork, 160.dp) }, title, text, modifier, actions)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyPlace(
    picture: @Composable () -> Unit,
    title: String,
    text: String,
    modifier: Modifier,
    actions: (@Composable () -> Unit)?,
) {
    Column(modifier.padding(Space.XLarge), horizontalAlignment = Alignment.CenterHorizontally) {
        picture()
        Text(
            title,
            Modifier.padding(top = Space.Large).semantics { heading() },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text,
            Modifier.padding(top = Space.XSmall).widthIn(max = 380.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actions != null) {
            FlowRow(
                Modifier.padding(top = Space.Large),
                horizontalArrangement = Arrangement.spacedBy(Space.Small, Alignment.CenterHorizontally),
            ) { actions() }
        }
    }
}

/** Short news that goes away by itself, with room for Undo. */
@Composable
fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { data ->
    Snackbar(data, shape = MaterialTheme.shapes.medium)
}

/** A panel that slides up from the bottom, for choices that belong to one button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.Large, 0.dp, Space.Large, Space.XLarge)) {
            title?.let {
                Text(it, Modifier.padding(bottom = Space.Medium).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

/** A menu on a raised surface, like dialogs and cards. */
@Composable
fun AppMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
    open,
    onDismiss,
    shape = MaterialTheme.shapes.medium,
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    content = content,
)

/** One choice of a menu. */
@Composable
fun MenuEntry(text: String, icon: ImageVector?, onClick: () -> Unit, enabled: Boolean = true, checked: Boolean = false) = DropdownMenuItem(
    text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
    leadingIcon = icon?.let { { Icon(it, null) } },
    trailingIcon = if (checked) ({ Icon(AppIcons.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
    enabled = enabled,
    colors = MenuDefaults.itemColors(leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant),
    contentPadding = PaddingValues(horizontal = Space.Large),
    onClick = onClick,
)
