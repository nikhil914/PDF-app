package io.github.nikhil914.pdfapp.readaloud

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.AppSheet
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.readaloud.resources.Res
import io.github.nikhil914.pdfapp.readaloud.resources.add_voices
import io.github.nikhil914.pdfapp.readaloud.resources.faster
import io.github.nikhil914.pdfapp.readaloud.resources.no_voice
import io.github.nikhil914.pdfapp.readaloud.resources.online_left_out
import io.github.nikhil914.pdfapp.readaloud.resources.other_languages
import io.github.nikhil914.pdfapp.readaloud.resources.slower
import io.github.nikhil914.pdfapp.readaloud.resources.speed
import io.github.nikhil914.pdfapp.readaloud.resources.voice
import io.github.nikhil914.pdfapp.speech.Narrator
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.primary
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** How fast the text is read, and by which voice. */
@Composable
internal fun VoiceOptions(narrator: Narrator, onDismiss: () -> Unit) = AppSheet(onDismiss) {
    val settings by narrator.settings.collectAsState()
    SpeedChoice(settings.speed, narrator::setSpeed)
    VoiceChoice(narrator)
}

@Composable
private fun SpeedChoice(speed: Float, onChange: (Float) -> Unit) {
    // The sentence begins again with each change, so only the end of a drag counts.
    var dragged by remember(speed) { mutableFloatStateOf(speed) }
    val name = stringResource(Res.string.speed)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        IconAction(AppIcons.Minus, stringResource(Res.string.slower), { onChange(speed.step(-1)) }, enabled = speed > Narrator.MIN_SPEED)
        Text(speedText(dragged), Modifier.widthIn(min = 44.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
        IconAction(AppIcons.Add, stringResource(Res.string.faster), { onChange(speed.step(1)) }, enabled = speed < Narrator.MAX_SPEED)
    }
    Slider(
        dragged,
        { dragged = it.step(0) },
        Modifier.semantics { contentDescription = name },
        valueRange = Narrator.MIN_SPEED..Narrator.MAX_SPEED,
        onValueChangeFinished = { onChange(dragged) },
    )
}

/** Moves by tenths and rounds to them. */
private fun Float.step(by: Int): Float = ((this * 10).roundToInt() + by) / 10f

@Composable
private fun VoiceChoice(narrator: Narrator) {
    LaunchedEffect(Unit) { narrator.refreshVoices() }
    val list by narrator.voices.collectAsState()
    val now by narrator.state.collectAsState()
    val settings by narrator.settings.collectAsState()
    val all = list?.voices ?: return
    val chosen = remember(all, now.language, settings) { narrator.voiceFor(now.language) }
    val (fitting, others) = remember(all, now.language) { all.partition { now.language == null || it.language.primary() == now.language } }
    var showingOthers by remember { mutableStateOf(fitting.isEmpty()) }
    Text(
        stringResource(Res.string.voice),
        Modifier.padding(top = Space.Medium).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
    if (all.isEmpty()) Text(stringResource(Res.string.no_voice), style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.selectableGroup()) {
        for (voice in fitting) VoiceRow(voice, voice == chosen) { narrator.setVoice(voice) }
        // One that was chosen for this language in spite of its own is not hidden.
        if (!showingOthers && chosen in others) chosen?.let { VoiceRow(it, true) {} }
        if (showingOthers) for (voice in others) VoiceRow(voice, voice == chosen) { narrator.setVoice(voice) }
    }
    if (others.isNotEmpty() && !showingOthers) TextButton({ showingOthers = true }) { Text(stringResource(Res.string.other_languages)) }
    if (list?.onlineLeftOut == true) {
        Text(
            stringResource(Res.string.online_left_out),
            Modifier.padding(vertical = Space.Small),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    narrator.engine.openVoiceSettings?.let { open ->
        OutlinedButton(open, Modifier.padding(top = Space.Small)) { Text(stringResource(Res.string.add_voices)) }
    }
}

@Composable
private fun VoiceRow(voice: Voice, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = TouchTarget).selectable(selected, role = Role.RadioButton, onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, onClick = null)
    Text(voice.name, Modifier.weight(1f).padding(horizontal = Space.Medium), style = MaterialTheme.typography.bodyMedium)
    Text(voice.language, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
