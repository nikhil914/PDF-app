package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.nikhil914.pdfapp.designsystem.resources.Res
import io.github.nikhil914.pdfapp.designsystem.resources.manrope_bold
import io.github.nikhil914.pdfapp.designsystem.resources.manrope_regular
import io.github.nikhil914.pdfapp.designsystem.resources.manrope_semibold
import org.jetbrains.compose.resources.Font

/** Manrope covers Latin, Greek, Cyrillic and Vietnamese. Other scripts fall back to the system's fonts. */
@Composable
internal fun appTypography(): Typography {
    val family = FontFamily(
        Font(Res.font.manrope_regular, FontWeight.Normal),
        Font(Res.font.manrope_semibold, FontWeight.SemiBold),
        Font(Res.font.manrope_bold, FontWeight.Bold),
    )
    return remember(family) { typography(family) }
}

private fun typography(family: FontFamily): Typography {
    fun style(weight: FontWeight, size: Float, line: Float, spacing: Float = 0f) =
        TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)
    return Typography(
        displayLarge = style(FontWeight.Bold, 48f, 56f, -0.8f),
        displayMedium = style(FontWeight.Bold, 40f, 48f, -0.6f),
        displaySmall = style(FontWeight.Bold, 34f, 42f, -0.5f),
        headlineLarge = style(FontWeight.Bold, 30f, 38f, -0.4f),
        headlineMedium = style(FontWeight.Bold, 26f, 34f, -0.3f),
        headlineSmall = style(FontWeight.Bold, 22f, 30f, -0.2f),
        titleLarge = style(FontWeight.Bold, 19f, 26f, -0.1f),
        titleMedium = style(FontWeight.SemiBold, 16f, 22f),
        titleSmall = style(FontWeight.SemiBold, 14f, 20f),
        bodyLarge = style(FontWeight.Normal, 16f, 24f),
        bodyMedium = style(FontWeight.Normal, 14f, 21f),
        bodySmall = style(FontWeight.Normal, 12.5f, 18f),
        labelLarge = style(FontWeight.SemiBold, 14f, 20f),
        labelMedium = style(FontWeight.SemiBold, 12f, 16f),
        labelSmall = style(FontWeight.SemiBold, 11f, 14f),
    )
}
