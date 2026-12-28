package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Distances between things. */
object Space {
    val XSmall = 4.dp
    val Small = 8.dp
    val Medium = 12.dp
    val Large = 16.dp
    val XLarge = 24.dp
    val XXLarge = 32.dp
}

/** The smallest size of anything that is tapped. */
val TouchTarget = 48.dp

enum class WidthClass {
    /** A phone held upright. */
    Compact,

    /** A small tablet, or a phone on its side. */
    Medium,

    /** A large tablet or a desktop window. */
    Expanded;

    companion object {
        fun of(width: Dp): WidthClass = when {
            width < 600.dp -> Compact
            width < 840.dp -> Medium
            else -> Expanded
        }
    }
}

/** For a narrow window, or one as low as a phone on its side. There the document needs the room of the bars. */
@Composable
fun isPhone(width: Dp): Boolean {
    // Both sides of the whole window: what is left above a keyboard is low on a tablet too, and
    // while a phone is being turned [width] can still be the old one.
    val window = LocalWindowInfo.current.containerSize
    if (window.width == 0 || window.height == 0) return WidthClass.of(width) == WidthClass.Compact
    return with(LocalDensity.current) { WidthClass.of(window.width.toDp()) == WidthClass.Compact || window.height.toDp() < LOW }
}

internal val LOW = 480.dp

val LocalReduceMotion = staticCompositionLocalOf { false }

object Motion {
    val Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** For what answers a touch: presses, selections, small panels. */
    @Composable
    fun <T> quick(): FiniteAnimationSpec<T> = spec(150)

    /** For what enters or leaves the screen. */
    @Composable
    fun <T> standard(): FiniteAnimationSpec<T> = spec(250)

    @Composable
    private fun <T> spec(millis: Int): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else tween(millis, easing = Easing)
}
