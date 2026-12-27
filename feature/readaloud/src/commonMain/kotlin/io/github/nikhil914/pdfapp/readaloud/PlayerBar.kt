package io.github.nikhil914.pdfapp.readaloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Space
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.readaloud.resources.Res
import io.github.nikhil914.pdfapp.readaloud.resources.add_voices
import io.github.nikhil914.pdfapp.readaloud.resources.back_to_page
import io.github.nikhil914.pdfapp.readaloud.resources.choose_voice
import io.github.nikhil914.pdfapp.readaloud.resources.next_sentence
import io.github.nikhil914.pdfapp.readaloud.resources.no_text
import io.github.nikhil914.pdfapp.readaloud.resources.no_voice
import io.github.nikhil914.pdfapp.readaloud.resources.no_voice_for_language
import io.github.nikhil914.pdfapp.readaloud.resources.online_voices_only
import io.github.nikhil914.pdfapp.readaloud.resources.page_of
import io.github.nikhil914.pdfapp.readaloud.resources.pause
import io.github.nikhil914.pdfapp.readaloud.resources.play
import io.github.nikhil914.pdfapp.readaloud.resources.preparing
import io.github.nikhil914.pdfapp.readaloud.resources.previous_sentence
import io.github.nikhil914.pdfapp.readaloud.resources.selection_on_page
import io.github.nikhil914.pdfapp.readaloud.resources.skipped_page
import io.github.nikhil914.pdfapp.readaloud.resources.skipped_pages
import io.github.nikhil914.pdfapp.readaloud.resources.sound_taken
import io.github.nikhil914.pdfapp.readaloud.resources.speed_times
import io.github.nikhil914.pdfapp.readaloud.resources.stop_reading
import io.github.nikhil914.pdfapp.readaloud.resources.voice_and_speed
import io.github.nikhil914.pdfapp.speech.Narration
import io.github.nikhil914.pdfapp.speech.NarrationProblem
import io.github.nikhil914.pdfapp.speech.Narrator
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * The controls while something is read aloud.
 *
 * @param isHere what is read is the document on screen; otherwise its name is shown
 * @param isAway the place being read is out of sight
 * @param onShow goes to the place being read
 */
@Composable
fun PlayerBar(narrator: Narrator, isHere: Boolean, isAway: Boolean, onShow: () -> Unit, modifier: Modifier = Modifier) {
    val now by narrator.state.collectAsState()
    val settings by narrator.settings.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    if (!now.isOn) return
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Notice(now, narrator.engine.openVoiceSettings) { choosing = true }
            Row(Modifier.fillMaxWidth().padding(Space.XSmall), verticalAlignment = Alignment.CenterVertically) {
                IconAction(AppIcons.Previous, stringResource(Res.string.previous_sentence), narrator::previous)
                FilledIconButton(narrator::toggle, Modifier.size(TouchTarget)) {
                    val label = stringResource(if (now.isPlaying) Res.string.pause else Res.string.play)
                    Icon(if (now.isPlaying) AppIcons.Pause else AppIcons.Play, label)
                }
                IconAction(AppIcons.Next, stringResource(Res.string.next_sentence), narrator::next)
                Whereabouts(now, isHere, isAway, onShow, Modifier.weight(1f))
                val options = stringResource(Res.string.voice_and_speed)
                TextButton({ choosing = true }, Modifier.semantics { contentDescription = options }) {
                    Text(speedText(settings.speed), Modifier.clearAndSetSemantics {}, maxLines = 1)
                }
                IconAction(AppIcons.Close, stringResource(Res.string.stop_reading), narrator::stop)
            }
        }
    }
    if (choosing) VoiceOptions(narrator) { choosing = false }
}

@Composable
private fun Whereabouts(now: Narration, isHere: Boolean, isAway: Boolean, onShow: () -> Unit, modifier: Modifier) {
    val page = now.page?.plus(1)
    val isElsewhere = !isHere || isAway
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = isElsewhere && page != null, role = Role.Button, onClick = onShow)
            .heightIn(min = TouchTarget)
            .padding(horizontal = Space.Small),
        verticalArrangement = Arrangement.Center,
    ) {
        if (!isHere) {
            Text(now.document?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            when {
                page == null -> if (now.isPlaying) stringResource(Res.string.preparing) else ""
                isElsewhere -> stringResource(Res.string.back_to_page, page)
                now.isSelection -> stringResource(Res.string.selection_on_page, page)
                else -> stringResource(Res.string.page_of, page, now.document?.pageCount ?: page)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isElsewhere && page != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** What keeps the voice from reading, with the step that helps, or what was passed over. */
@Composable
private fun Notice(now: Narration, openVoiceSettings: (() -> Unit)?, onChoose: () -> Unit) {
    val problem = now.problem
    if (problem == null) {
        val skipped = now.skipped ?: return
        val text = if (skipped.first == skipped.last) {
            stringResource(Res.string.skipped_page, skipped.first + 1)
        } else {
            stringResource(Res.string.skipped_pages, skipped.first + 1, skipped.last + 1)
        }
        return Banner(text)
    }
    val text = when (problem) {
        is NarrationProblem.NoVoice -> stringResource(if (problem.onlineLeftOut) Res.string.online_voices_only else Res.string.no_voice)
        is NarrationProblem.NoVoiceFor -> stringResource(Res.string.no_voice_for_language)
        NarrationProblem.NoText -> stringResource(Res.string.no_text)
        NarrationProblem.SoundTaken -> stringResource(Res.string.sound_taken)
        is NarrationProblem.Failed -> problem.message
    }
    val action: (@Composable () -> Unit)? = when (problem) {
        is NarrationProblem.NoVoice -> openVoiceSettings?.let { { TextButton(it) { Text(stringResource(Res.string.add_voices)) } } }
        is NarrationProblem.NoVoiceFor, is NarrationProblem.Failed -> ({ TextButton(onChoose) { Text(stringResource(Res.string.choose_voice)) } })
        NarrationProblem.NoText, NarrationProblem.SoundTaken -> null
    }
    Banner(text, tone = Tone.Warning, action = action)
}

/** "1×", "1.3×". */
@Composable
internal fun speedText(speed: Float): String {
    val tenths = (speed * 10).roundToInt()
    return stringResource(Res.string.speed_times, if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}")
}
