package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Raised surfaces are surfaceContainerHigh: white on the warm page by day, a lighter grey by night.
private val Light = lightColorScheme(
    primary = Color(0xFFA83A14),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDFD2),
    onPrimaryContainer = Color(0xFF4A1400),
    secondary = Color(0xFF6B574E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1E3DA),
    onSecondaryContainer = Color(0xFF33211A),
    tertiary = Color(0xFF2C5AA0),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCE6FF),
    onTertiaryContainer = Color(0xFF1B3A78),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFCE2DF),
    onErrorContainer = Color(0xFF611410),
    background = Color(0xFFF8F5F1),
    onBackground = Color(0xFF221B18),
    surface = Color(0xFFF8F5F1),
    onSurface = Color(0xFF221B18),
    surfaceVariant = Color(0xFFEDE6E0),
    onSurfaceVariant = Color(0xFF5A4A43),
    surfaceTint = Color(0xFFA83A14),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDFD8D1),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCFAF8),
    surfaceContainer = Color(0xFFF0EAE4),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE8E0D9),
    outline = Color(0xFF857269),
    outlineVariant = Color(0xFFDDD2CA),
    inverseSurface = Color(0xFF352E2A),
    inverseOnSurface = Color(0xFFFBF1EB),
    inversePrimary = Color(0xFFFFB595),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB595),
    onPrimary = Color(0xFF571C00),
    primaryContainer = Color(0xFF7A2C0C),
    onPrimaryContainer = Color(0xFFFFDFD2),
    secondary = Color(0xFFDDC1B5),
    onSecondary = Color(0xFF3D2C25),
    secondaryContainer = Color(0xFF4A3830),
    onSecondaryContainer = Color(0xFFF6E2D8),
    tertiary = Color(0xFFAFC7FF),
    onTertiary = Color(0xFF102E63),
    tertiaryContainer = Color(0xFF243B6B),
    onTertiaryContainer = Color(0xFFD3E0FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF7A201A),
    onErrorContainer = Color(0xFFFFDAD5),
    background = Color(0xFF161312),
    onBackground = Color(0xFFEDE3DD),
    surface = Color(0xFF161312),
    onSurface = Color(0xFFEDE3DD),
    surfaceVariant = Color(0xFF443A35),
    onSurfaceVariant = Color(0xFFD3C2B9),
    surfaceTint = Color(0xFFFFB595),
    surfaceBright = Color(0xFF3E3733),
    surfaceDim = Color(0xFF161312),
    surfaceContainerLowest = Color(0xFF100D0C),
    surfaceContainerLow = Color(0xFF1D1917),
    surfaceContainer = Color(0xFF221D1B),
    surfaceContainerHigh = Color(0xFF2B2623),
    surfaceContainerHighest = Color(0xFF38312D),
    outline = Color(0xFFA08D84),
    outlineVariant = Color(0xFF4B413B),
    inverseSurface = Color(0xFFEDE3DD),
    inverseOnSurface = Color(0xFF352E2A),
    inversePrimary = Color(0xFFA83A14),
)

/** The kinds of tools. Each has a quiet colour of its own, which never stands alone: there is always a label. */
enum class ToolFamily { MarkUp, Sign, Organize, Protect }

/** A background and what is written on it. */
@Immutable
class ColorPair(val container: Color, val content: Color)

@Immutable
private class FamilyColors(val markUp: ColorPair, val sign: ColorPair, val organize: ColorPair, val protect: ColorPair)

private val LightFamilies = FamilyColors(
    markUp = ColorPair(Color(0xFFFFE8B0), Color(0xFF543A00)),
    sign = ColorPair(Color(0xFFDCE6FF), Color(0xFF1B3A78)),
    organize = ColorPair(Color(0xFFD3EEDC), Color(0xFF124A2A)),
    protect = ColorPair(Color(0xFFEDDDF6), Color(0xFF52246B)),
)

private val DarkFamilies = FamilyColors(
    markUp = ColorPair(Color(0xFF4E3A08), Color(0xFFFFDF9A)),
    sign = ColorPair(Color(0xFF243B6B), Color(0xFFD3E0FF)),
    organize = ColorPair(Color(0xFF1E4A30), Color(0xFFBFEACD)),
    protect = ColorPair(Color(0xFF4B2B5E), Color(0xFFEFD8FB)),
)

private val LocalFamilyColors = staticCompositionLocalOf { LightFamilies }

val ToolFamily.colors: ColorPair
    @Composable get() = LocalFamilyColors.current.let {
        when (this) {
            ToolFamily.MarkUp -> it.markUp
            ToolFamily.Sign -> it.sign
            ToolFamily.Organize -> it.organize
            ToolFamily.Protect -> it.protect
        }
    }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PdfAppTheme(
    dark: Boolean = isSystemInDarkTheme(),
    /** Changes appear at once instead of moving. */
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalFamilyColors provides if (dark) DarkFamilies else LightFamilies,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            shapes = AppShapes,
            typography = appTypography(),
            content = content,
        )
    }
}
