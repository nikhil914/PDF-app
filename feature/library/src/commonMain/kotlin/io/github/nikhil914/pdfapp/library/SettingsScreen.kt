package io.github.nikhil914.pdfapp.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.data.Appearance
import io.github.nikhil914.pdfapp.data.ThemeChoice
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.library.resources.Res
import io.github.nikhil914.pdfapp.library.resources.back
import io.github.nikhil914.pdfapp.library.resources.licences
import io.github.nikhil914.pdfapp.library.resources.licences_text
import io.github.nikhil914.pdfapp.library.resources.page_colours
import io.github.nikhil914.pdfapp.library.resources.page_colours_dark
import io.github.nikhil914.pdfapp.library.resources.page_colours_invert
import io.github.nikhil914.pdfapp.library.resources.page_colours_light
import io.github.nikhil914.pdfapp.library.resources.page_colours_sepia
import io.github.nikhil914.pdfapp.library.resources.page_colours_text
import io.github.nikhil914.pdfapp.library.resources.pen_only
import io.github.nikhil914.pdfapp.library.resources.pen_only_text
import io.github.nikhil914.pdfapp.library.resources.pictures
import io.github.nikhil914.pdfapp.library.resources.pictures_clear
import io.github.nikhil914.pdfapp.library.resources.pictures_none
import io.github.nikhil914.pdfapp.library.resources.pictures_size
import io.github.nikhil914.pdfapp.library.resources.privacy_files
import io.github.nikhil914.pdfapp.library.resources.privacy_network
import io.github.nikhil914.pdfapp.library.resources.reduce_motion
import io.github.nikhil914.pdfapp.library.resources.reduce_motion_text
import io.github.nikhil914.pdfapp.library.resources.section_about
import io.github.nikhil914.pdfapp.library.resources.section_look
import io.github.nikhil914.pdfapp.library.resources.section_mark_up
import io.github.nikhil914.pdfapp.library.resources.section_privacy
import io.github.nikhil914.pdfapp.library.resources.section_reading
import io.github.nikhil914.pdfapp.library.resources.section_storage
import io.github.nikhil914.pdfapp.library.resources.settings
import io.github.nikhil914.pdfapp.library.resources.theme
import io.github.nikhil914.pdfapp.library.resources.theme_dark
import io.github.nikhil914.pdfapp.library.resources.theme_light
import io.github.nikhil914.pdfapp.library.resources.theme_system
import io.github.nikhil914.pdfapp.library.resources.your_name
import io.github.nikhil914.pdfapp.library.resources.your_name_text
import org.jetbrains.compose.resources.stringResource

/** What the settings page asks the app to keep. */
class SettingsActions(
    val onAppearance: (Appearance) -> Unit,
    val onReadingMode: (ReadingMode) -> Unit,
    val onAuthor: (String) -> Unit,
    val onPenOnly: (Boolean) -> Unit,
    val onClearPictures: () -> Unit,
)

/**
 * @param readingMode the colours that a document opens with
 * @param author the name on comments
 * @param pictures how much room the pictures of recent files take, as text; empty when there are none, null where none are kept
 */
@Composable
fun SettingsScreen(
    appearance: Appearance,
    readingMode: ReadingMode,
    author: String,
    penOnly: Boolean,
    pictures: String?,
    actions: SettingsActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OnBack(action = onClose)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val margin = maxOf(Space.Large, (maxWidth - CONTENT_WIDTH) / 2)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(margin, Space.Small, margin, Space.XXLarge),
            verticalArrangement = Arrangement.spacedBy(Space.Large),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(AppIcons.Back, stringResource(Res.string.back), onClose)
                Text(
                    stringResource(Res.string.settings),
                    Modifier.padding(start = Space.XSmall).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Section(AppIcons.Display, stringResource(Res.string.section_look)) {
                Label(stringResource(Res.string.theme))
                Choices(ThemeChoice.entries, appearance.theme, { it.label }, { actions.onAppearance(appearance.copy(theme = it)) }) { ThemePicture(it) }
                Toggle(
                    stringResource(Res.string.reduce_motion),
                    stringResource(Res.string.reduce_motion_text),
                    appearance.reduceMotion,
                ) { actions.onAppearance(appearance.copy(reduceMotion = it)) }
            }
            Section(AppIcons.Contents, stringResource(Res.string.section_reading)) {
                Label(stringResource(Res.string.page_colours), stringResource(Res.string.page_colours_text))
                Choices(ReadingMode.entries, readingMode, { it.label }, actions.onReadingMode) { ColoursPicture(it) }
            }
            Section(AppIcons.MarkUp, stringResource(Res.string.section_mark_up)) {
                // The field keeps its own words, so that the cursor stays put while they are being saved.
                var name by rememberSaveable { mutableStateOf(author) }
                OutlinedTextField(
                    name,
                    {
                        name = it
                        actions.onAuthor(it.trim())
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.your_name)) },
                    supportingText = { Text(stringResource(Res.string.your_name_text)) },
                    singleLine = true,
                )
                Toggle(stringResource(Res.string.pen_only), stringResource(Res.string.pen_only_text), penOnly, actions.onPenOnly)
            }
            if (pictures != null) {
                Section(AppIcons.Pictures, stringResource(Res.string.section_storage)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.Medium)) {
                        Label(
                            stringResource(Res.string.pictures),
                            if (pictures.isEmpty()) stringResource(Res.string.pictures_none) else stringResource(Res.string.pictures_size, pictures),
                            Modifier.weight(1f),
                        )
                        OutlinedButton(actions.onClearPictures, enabled = pictures.isNotEmpty()) { Text(stringResource(Res.string.pictures_clear)) }
                    }
                }
            }
            Section(AppIcons.Protect, stringResource(Res.string.section_privacy)) {
                Text(stringResource(Res.string.privacy_files), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.privacy_network), style = MaterialTheme.typography.bodyMedium)
            }
            Section(AppIcons.Info, stringResource(Res.string.section_about)) { Licences() }
        }
    }
}

@Composable
private fun Section(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(Space.Large),
        verticalArrangement = Arrangement.spacedBy(Space.Medium),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        content()
    }
}

@Composable
private fun Label(title: String, text: String? = null, modifier: Modifier = Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    if (text != null) Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Toggle(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .heightIn(min = TouchTarget)
        .clip(MaterialTheme.shapes.small)
        .toggleable(checked, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Space.Medium),
) {
    Label(title, text, Modifier.weight(1f))
    Switch(checked, null)
}

/** One of a few, each shown as a small picture. */
@Composable
private fun <T> Choices(
    options: List<T>,
    chosen: T,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
    picture: @Composable (T) -> Unit,
) = Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
    for (option in options) {
        val selected = option == chosen
        val shape = MaterialTheme.shapes.medium
        val colors = MaterialTheme.colorScheme
        Column(
            Modifier
                .weight(1f)
                .clip(shape)
                .background(if (selected) colors.primaryContainer else colors.surface)
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                .selectable(selected, role = Role.RadioButton) { onChoose(option) }
                .padding(Space.Small),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            picture(option)
            // Two lines everywhere, so that all of them are equally tall.
            Text(
                label(option),
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private val ThemeChoice.label: String
    @Composable get() = stringResource(
        when (this) {
            ThemeChoice.System -> Res.string.theme_system
            ThemeChoice.Light -> Res.string.theme_light
            ThemeChoice.Dark -> Res.string.theme_dark
        },
    )

private val ReadingMode.label: String
    @Composable get() = stringResource(
        when (this) {
            ReadingMode.Light -> Res.string.page_colours_light
            ReadingMode.Sepia -> Res.string.page_colours_sepia
            ReadingMode.Dark -> Res.string.page_colours_dark
            ReadingMode.SmartInvert -> Res.string.page_colours_invert
        },
    )

@Composable
private fun ThemePicture(theme: ThemeChoice) = Picture {
    if (theme != ThemeChoice.Dark) Paper(LIGHT, LIGHT_INK, Modifier.weight(1f))
    if (theme != ThemeChoice.Light) Paper(DARK, DARK_INK, Modifier.weight(1f))
}

/** The same colours as the reader gives to white paper and black ink. */
@Composable
private fun ColoursPicture(mode: ReadingMode) = Picture {
    when (mode) {
        ReadingMode.Light -> Paper(Color.White, Color(0xFF444444), Modifier.weight(1f))
        ReadingMode.Sepia -> Paper(Color(0xFFF6EBD5), Color(0xFF5B4B36), Modifier.weight(1f))
        ReadingMode.Dark -> Paper(Color(0xFF1A1A1A), Color(0xFFE0E0E0), Modifier.weight(1f))
        // Only here do pictures keep their colours.
        ReadingMode.SmartInvert -> Paper(Color.Black, Color.White, Modifier.weight(1f), picture = Color(0xFFE8A33D))
    }
}

@Composable
private fun Picture(content: @Composable RowScope.() -> Unit) = Row(
    Modifier
        .size(56.dp, 44.dp)
        .clip(RoundedCornerShape(6.dp))
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
    content = content,
)

@Composable
private fun Paper(paper: Color, ink: Color, modifier: Modifier, picture: Color? = null) = Column(
    modifier.fillMaxHeight().background(paper).padding(6.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    if (picture != null) Box(Modifier.fillMaxWidth().height(12.dp).background(picture, RoundedCornerShape(2.dp)))
    for (width in if (picture == null) listOf(1f, 1f, 0.6f) else listOf(1f, 0.6f)) {
        Box(Modifier.fillMaxWidth(width).height(3.dp).background(ink.copy(alpha = 0.75f), RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun Licences() {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TouchTarget)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button) { open = !open },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(stringResource(Res.string.licences), stringResource(Res.string.licences_text), Modifier.weight(1f))
        Icon(AppIcons.ChevronRight, null, Modifier.rotate(if (open) 90f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!open) return
    // It opens at the end of the page, below what is on screen.
    val list = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { list.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(list), verticalArrangement = Arrangement.spacedBy(Space.Medium)) {
        for ((name, licence) in LICENCES) {
            Column {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(licence, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Names of works and licences, which stay as they are in every language. */
private val LICENCES = listOf(
    "PDFium" to "BSD 3-Clause, Apache License 2.0",
    "Nucleus PDFium" to "MIT License",
    "KitePDF" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
    "Compose Multiplatform, AndroidX" to "Apache License 2.0",
    "Skia" to "BSD 3-Clause",
    "ONNX Runtime" to "MIT License",
    "PP-OCRv6 models by PaddlePaddle, RapidOCR" to "Apache License 2.0",
    "Java Native Access" to "Apache License 2.0",
    "Manrope" to "SIL Open Font License 1.1",
    "Dancing Script" to "SIL Open Font License 1.1",
)

private val CONTENT_WIDTH = 680.dp
private val LIGHT = Color(0xFFFFF8F3)
private val LIGHT_INK = Color(0xFF6B5A50)
private val DARK = Color(0xFF1D1815)
private val DARK_INK = Color(0xFFE9DDD5)
