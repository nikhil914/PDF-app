package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import io.github.nikhil914.pdfapp.domain.ReadingMode

internal class ReadingColors(
    val paper: Color,
    val desk: Color,
    val filter: ColorFilter?,
    val selection: Color,
    val hit: Color,
    val activeHit: Color,
    /** Pictures are drawn without [filter]. */
    val keepsImages: Boolean = false,
)

private fun matrix(scale: Triple<Float, Float, Float>, shift: Float) = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            scale.first, 0f, 0f, 0f, shift,
            0f, scale.second, 0f, 0f, shift,
            0f, 0f, scale.third, 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private val light = ReadingColors(
    paper = Color.White,
    desk = Color(0xFFDCD6D2),
    filter = null,
    selection = Color(0x553B82F6),
    hit = Color(0x66FFD400),
    activeHit = Color(0x99FF8A00),
)

private val sepia = ReadingColors(
    paper = Color(0xFFF6EBD5),
    desk = Color(0xFFD6CAB2),
    filter = matrix(Triple(0.965f, 0.922f, 0.835f), 0f),
    selection = light.selection,
    hit = light.hit,
    activeHit = light.activeHit,
)

// White paper becomes 26 and black ink 224: softer than a full inversion.
private val dark = ReadingColors(
    paper = Color(0xFF1A1A1A),
    desk = Color(0xFF0E0E0E),
    filter = matrix(Triple(-0.776f, -0.776f, -0.776f), 224f),
    selection = Color(0x665B9DFF),
    hit = Color(0x66C9A400),
    activeHit = Color(0x99E07800),
)

private val smartInvert = ReadingColors(
    paper = Color.Black,
    desk = Color(0xFF161616),
    filter = matrix(Triple(-1f, -1f, -1f), 255f),
    selection = dark.selection,
    hit = dark.hit,
    activeHit = dark.activeHit,
    keepsImages = true,
)

internal fun colorsFor(mode: ReadingMode): ReadingColors = when (mode) {
    ReadingMode.Light -> light
    ReadingMode.Sepia -> sepia
    ReadingMode.Dark -> dark
    ReadingMode.SmartInvert -> smartInvert
}
