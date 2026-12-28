package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.resources.Res
import io.github.nikhil914.pdfapp.designsystem.resources.art_damaged
import io.github.nikhil914.pdfapp.designsystem.resources.art_empty
import io.github.nikhil914.pdfapp.designsystem.resources.art_locked
import io.github.nikhil914.pdfapp.designsystem.resources.art_marking
import io.github.nikhil914.pdfapp.designsystem.resources.art_nothing_found
import io.github.nikhil914.pdfapp.designsystem.resources.art_private
import io.github.nikhil914.pdfapp.designsystem.resources.art_reading
import io.github.nikhil914.pdfapp.designsystem.resources.art_success
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** The illustrations. The originals are in the art folder. */
enum class Artwork(internal val picture: DrawableResource, internal val family: ToolFamily) {
    Reading(Res.drawable.art_reading, ToolFamily.MarkUp),
    Marking(Res.drawable.art_marking, ToolFamily.Sign),
    Private(Res.drawable.art_private, ToolFamily.Organize),
    Empty(Res.drawable.art_empty, ToolFamily.MarkUp),
    NothingFound(Res.drawable.art_nothing_found, ToolFamily.Sign),
    Damaged(Res.drawable.art_damaged, ToolFamily.Protect),
    Success(Res.drawable.art_success, ToolFamily.Organize),
    Locked(Res.drawable.art_locked, ToolFamily.Protect),
}

/** [artwork] on a round backdrop that follows the theme. The text beside it says the same, so it has no name of its own. */
@Composable
fun Illustration(artwork: Artwork, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(artwork.family.colors.container, CircleShape), contentAlignment = Alignment.Center) {
        Image(painterResource(artwork.picture), null, Modifier.fillMaxSize(PICTURE_SHARE))
    }
}

/** [artwork] above the title of a dialog. It is small on a phone on its side, where the words need the room. */
@Composable
fun DialogIllustration(artwork: Artwork) {
    val height = LocalWindowInfo.current.containerSize.height
    val low = height != 0 && with(LocalDensity.current) { height.toDp() } < LOW
    Illustration(artwork, if (low) 40.dp else 96.dp)
}

private const val PICTURE_SHARE = 0.8f
