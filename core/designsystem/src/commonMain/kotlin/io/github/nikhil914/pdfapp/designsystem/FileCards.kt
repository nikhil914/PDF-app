package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.resources.Res
import io.github.nikhil914.pdfapp.designsystem.resources.file_favourite
import io.github.nikhil914.pdfapp.designsystem.resources.file_locked
import io.github.nikhil914.pdfapp.designsystem.resources.file_progress
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** A file as lists show it. */
class FileSummary(
    val name: String,
    /** A second line, such as the page it was left at. */
    val detail: String,
    /** How far it has been read, from 0 to 1. */
    val progress: Float,
    /** The first page, once it is there. */
    val preview: ImageBitmap? = null,
    /** Its content must not be shown before the password is given. */
    val locked: Boolean = false,
    val favourite: Boolean = false,
)

/** The top of the first page, or a stand-in while there is none. */
@Composable
fun PagePreview(preview: ImageBitmap?, locked: Boolean, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small) {
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(preview.takeUnless { locked }, Modifier.fillMaxSize(), Motion.standard()) { image ->
            if (image != null) {
                Image(image, null, Modifier.fillMaxSize().background(Color.White), Alignment.TopCenter, ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (locked) AppIcons.Lock else AppIcons.Document,
                        if (locked) stringResource(Res.string.file_locked) else null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** A thin bar that says how far a document has been read. */
@Composable
fun ReadingProgress(progress: Float, modifier: Modifier = Modifier) {
    val read = stringResource(Res.string.file_progress, (progress * 100).roundToInt())
    Box(
        modifier.height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics { contentDescription = read },
    ) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

/** A file with a large preview, for grids. [menu] is placed beside its name. */
@Composable
fun FileCard(file: FileSummary, onOpen: () -> Unit, modifier: Modifier = Modifier, menu: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Box(Modifier.fillMaxWidth().padding(Space.Small, Space.Small, Space.Small, 0.dp)) {
            PagePreview(file.preview, file.locked, Modifier.fillMaxWidth().aspectRatio(1.15f))
            if (file.favourite) FavouriteMark(Modifier.align(Alignment.TopStart).padding(6.dp))
        }
        Row(Modifier.padding(start = Space.Medium), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = Space.Small)) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Detail(file.detail)
            }
            menu()
        }
        ReadingProgress(file.progress, Modifier.fillMaxWidth().padding(Space.Medium, 0.dp, Space.Medium, Space.Medium))
    }
}

/** The same file as one line of a list. */
@Composable
fun FileRow(file: FileSummary, onOpen: () -> Unit, modifier: Modifier = Modifier, menu: @Composable () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(Space.Small, Space.Small, 0.dp, Space.Small),
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagePreview(file.preview, file.locked, Modifier.size(44.dp, 56.dp), MaterialTheme.shapes.extraSmall)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    file.name,
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (file.favourite) {
                    Icon(
                        AppIcons.StarFilled,
                        stringResource(Res.string.file_favourite),
                        Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Detail(file.detail)
            ReadingProgress(file.progress, Modifier.padding(top = 2.dp).width(120.dp))
        }
        menu()
    }
}

@Composable
private fun Detail(text: String) = Text(
    text,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun FavouriteMark(modifier: Modifier) {
    Box(
        modifier.size(26.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            AppIcons.StarFilled,
            stringResource(Res.string.file_favourite),
            Modifier.size(15.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
