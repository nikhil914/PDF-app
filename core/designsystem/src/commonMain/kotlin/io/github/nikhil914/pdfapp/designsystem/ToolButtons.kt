package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The icon of a tool on the colour of its family. */
@Composable
fun ToolBadge(icon: ImageVector, family: ToolFamily, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val colors = family.colors
    Box(modifier.size(size).background(colors.container, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = colors.content)
    }
}

/** A tool as a large card, for starting something from the home screen. */
@Composable
fun ToolTile(icon: ImageVector, label: String, family: ToolFamily, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.Small, Space.Medium),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        ToolBadge(icon, family)
        // Two lines everywhere, so that the tiles of a row stay equally tall.
        Text(
            label,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** A tool that takes a whole row, with a line that says what it does. */
@Composable
fun WideToolTile(icon: ImageVector, label: String, text: String, family: ToolFamily, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.Medium),
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(icon, family)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A tool with its name below the icon, for bars and trays. A chosen one shows the colour of [family]. */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    family: ToolFamily? = null,
) {
    val colors = family?.colors ?: ColorPair(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    val container by animateColorAsState(if (selected) colors.container else colors.container.copy(alpha = 0f), Motion.quick())
    Column(
        modifier
            .defaultMinSize(minWidth = 60.dp, minHeight = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(container)
            .selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else DISABLED)
            .padding(Space.XSmall, 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        val content = if (selected) colors.content else MaterialTheme.colorScheme.onSurface
        Icon(icon, null, Modifier.size(24.dp), tint = content)
        val style = MaterialTheme.typography.labelMedium
        Text(
            label,
            color = content,
            autoSize = TextAutoSize.StepBased(minFontSize = with(LocalDensity.current) { SMALLEST.toSp() }, maxFontSize = style.fontSize),
            // A single word shrinks before it is cut.
            maxLines = if (' ' in label) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = style,
        )
    }
}

/** An icon alone, for what everybody knows. [label] is what screen readers say. */
@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    IconButton(onClick, modifier.size(TouchTarget), enabled = enabled) {
        Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = DISABLED))
    }
}

private const val DISABLED = 0.38f

/** The size of a label when large letters leave it no room. */
private val SMALLEST = 11.dp
