package io.github.nikhil914.pdfapp.editing.tools

import io.github.nikhil914.pdfapp.domain.AnnotationStyle
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class Tool(val label: String) {
    Highlight("Highlight text"),
    Underline("Underline text"),
    Squiggly("Squiggly underline"),
    StrikeOut("Strike through text"),
    Pen("Pen"),
    Brush("Highlighter"),
    Eraser("Eraser"),
    Line("Line"),
    Arrow("Arrow"),
    Rectangle("Rectangle"),
    Ellipse("Ellipse"),
    Cloud("Cloud"),
    Text("Text box"),
    Callout("Callout"),
    Note("Note"),
    Stamp("Stamp"),
    ;

    val marksText: Boolean get() = this == Highlight || this == Underline || this == Squiggly || this == StrikeOut
    val hasWidth: Boolean get() = this in setOf(Pen, Brush, Line, Arrow, Rectangle, Ellipse, Cloud, Text, Callout)
    val hasFill: Boolean get() = this in setOf(Rectangle, Ellipse, Cloud, Text, Callout)
    val hasText: Boolean get() = this == Text || this == Callout
}

@Serializable
data class StampChoice(
    val title: String,
    val color: PdfColor,
    /** Adds who placed it and when. */
    val signed: Boolean = false,
) {
    companion object {
        val Presets = listOf(
            StampChoice("APPROVED", PdfColor(0x1A7F37)),
            StampChoice("REJECTED", PdfColor(0xC62828)),
            StampChoice("REVIEWED", PdfColor(0x1A4FBF), signed = true),
            StampChoice("DRAFT", PdfColor(0x6D4C41)),
            StampChoice("CONFIDENTIAL", PdfColor(0xC62828)),
            StampChoice("FINAL", PdfColor(0x1A7F37)),
        )
    }
}

/** What is remembered from one document to the next. */
@Serializable
data class ToolSettings(
    val author: String = "",
    val styles: Map<Tool, AnnotationStyle> = emptyMap(),
    val fontSize: Float = 12f,
    val textColor: PdfColor = PdfColor.Black,
    /** Removes whole strokes instead of rubbing out a part. */
    val eraseWholeStrokes: Boolean = false,
    /** In points. */
    val eraserRadius: Float = 6f,
    val stamp: StampChoice = StampChoice.Presets[0],
    val ownStamps: List<StampChoice> = emptyList(),
    /** Only a stylus draws; fingers scroll. Turns itself on when a stylus is first used. */
    val penOnly: Boolean = false,
    /** Last used first. */
    val recentColors: List<PdfColor> = emptyList(),
) {
    fun style(tool: Tool): AnnotationStyle = styles[tool] ?: when (tool) {
        Tool.Highlight -> AnnotationStyle(PdfColor(0xFFE24A))
        Tool.Underline -> AnnotationStyle(PdfColor(0x2E7D32))
        Tool.Squiggly, Tool.StrikeOut -> AnnotationStyle(PdfColor(0xD32F2F))
        Tool.Pen -> AnnotationStyle(PdfColor(0x1A4FBF), width = 2f)
        Tool.Brush -> AnnotationStyle(PdfColor(0x9BE37A), 0.7f, 14f)
        Tool.Text -> AnnotationStyle(PdfColor.Black, width = 0f)
        Tool.Callout -> AnnotationStyle(PdfColor(0xD32F2F), width = 1f, fill = PdfColor(0xFFFFFF))
        Tool.Note -> AnnotationStyle(PdfColor(0xFFD54F))
        else -> AnnotationStyle(PdfColor(0xD32F2F), width = 2f)
    }
}

/** A text box waiting for its words. */
data class TextRequest(val annotation: PdfAnnotation, val isNew: Boolean)

data class ToolState(
    /** Null while reading; annotations can then be tapped, moved and resized. */
    val tool: Tool? = null,
    val settings: ToolSettings = ToolSettings(),
    val selected: String? = null,
    /** What the running gesture is drawing. */
    val drawing: PdfAnnotation? = null,
    /** Annotations as the running gesture leaves them; null hides one. */
    val changing: Map<String, PdfAnnotation?> = emptyMap(),
    val textRequest: TextRequest? = null,
    /** The annotation whose comment is open. */
    val open: String? = null,
)

private val json = Json { ignoreUnknownKeys = true }

fun ToolSettings.toJson(): String = json.encodeToString(this)

/** Unreadable settings are replaced by the defaults. */
fun toolSettingsFrom(text: String?): ToolSettings? =
    text?.let { runCatching { json.decodeFromString<ToolSettings>(it) }.getOrNull() }
