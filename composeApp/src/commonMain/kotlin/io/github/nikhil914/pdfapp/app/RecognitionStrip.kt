package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.recognize_cancel
import io.github.nikhil914.pdfapp.app.resources.recognize_continue
import io.github.nikhil914.pdfapp.app.resources.recognize_ok
import io.github.nikhil914.pdfapp.app.resources.recognize_page
import io.github.nikhil914.pdfapp.app.resources.recognize_preparing
import io.github.nikhil914.pdfapp.app.resources.recognize_signed
import io.github.nikhil914.pdfapp.app.resources.recognize_stop
import io.github.nikhil914.pdfapp.app.resources.recognize_stopping
import io.github.nikhil914.pdfapp.app.resources.recognize_writing
import io.github.nikhil914.pdfapp.assist.RecognitionState
import io.github.nikhil914.pdfapp.assist.TextRecognition
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import org.jetbrains.compose.resources.stringResource

/** How far text recognition is and what came of it. Takes no room while there is nothing to tell. */
@Composable
internal fun RecognitionStrip(recognition: TextRecognition, modifier: Modifier = Modifier) {
    val state by recognition.state.collectAsState()
    when (val now = state) {
        RecognitionState.Idle -> Unit
        RecognitionState.Preparing -> Strip(stringResource(Res.string.recognize_preparing), modifier, progress = null) {
            TextButton(recognition::stop) { Text(stringResource(Res.string.recognize_stop)) }
        }
        is RecognitionState.Reading -> Strip(
            if (now.stopping) {
                stringResource(Res.string.recognize_stopping)
            } else {
                stringResource(Res.string.recognize_page, now.done + 1, now.total)
            },
            modifier,
            progress = now.done / now.total.toFloat(),
        ) {
            TextButton(recognition::stop, enabled = !now.stopping) { Text(stringResource(Res.string.recognize_stop)) }
        }
        RecognitionState.Writing -> Strip(stringResource(Res.string.recognize_writing), modifier, progress = 1f)
        RecognitionState.Signed -> Strip(stringResource(Res.string.recognize_signed), modifier) {
            TextButton(recognition::dismiss) { Text(stringResource(Res.string.recognize_cancel)) }
            TextButton({ recognition.start(despiteSignatures = true) }) { Text(stringResource(Res.string.recognize_continue)) }
        }
        is RecognitionState.Finished -> Strip(now.message, modifier) {
            TextButton(recognition::dismiss) { Text(stringResource(Res.string.recognize_ok)) }
        }
    }
}

/** With a bar above it that shows the share done, or that work goes on when that is not known. */
@Composable
private fun Strip(message: String, modifier: Modifier, progress: Float?, buttons: @Composable () -> Unit = {}) = Column(modifier.fillMaxWidth()) {
    if (progress == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
    }
    Strip(message, Modifier, buttons)
}

@Composable
private fun Strip(message: String, modifier: Modifier, buttons: @Composable () -> Unit) = Column(modifier.fillMaxWidth()) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.RecognizeText, null, Modifier.size(20.dp))
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            buttons()
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
