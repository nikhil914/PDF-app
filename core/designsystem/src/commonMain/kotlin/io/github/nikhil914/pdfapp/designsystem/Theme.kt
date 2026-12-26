package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF9A3412),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCD),
    onPrimaryContainer = Color(0xFF380D00),
    secondaryContainer = Color(0xFFF3DFD7),
    onSecondaryContainer = Color(0xFF2B1710),
    background = Color(0xFFFBF8F6),
    onBackground = Color(0xFF211A17),
    surface = Color(0xFFFBF8F6),
    onSurface = Color(0xFF211A17),
    surfaceVariant = Color(0xFFEFE6E1),
    onSurfaceVariant = Color(0xFF53433D),
    surfaceContainer = Color(0xFFF3EDE9),
    surfaceContainerHigh = Color(0xFFEDE6E2),
    outlineVariant = Color(0xFFDACFC9),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB597),
    onPrimary = Color(0xFF5B1B00),
    primaryContainer = Color(0xFF7D2D0B),
    onPrimaryContainer = Color(0xFFFFDBCD),
    secondaryContainer = Color(0xFF4A3931),
    onSecondaryContainer = Color(0xFFF3DFD7),
    background = Color(0xFF181311),
    onBackground = Color(0xFFEDE0DB),
    surface = Color(0xFF181311),
    onSurface = Color(0xFFEDE0DB),
    surfaceVariant = Color(0xFF453A35),
    onSurfaceVariant = Color(0xFFD8C2BA),
    surfaceContainer = Color(0xFF251E1B),
    surfaceContainerHigh = Color(0xFF302825),
    outlineVariant = Color(0xFF4A3F3A),
)

@Composable
fun PdfAppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
