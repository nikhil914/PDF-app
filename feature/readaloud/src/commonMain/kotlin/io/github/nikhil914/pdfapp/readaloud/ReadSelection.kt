package io.github.nikhil914.pdfapp.readaloud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.readaloud.resources.Res
import io.github.nikhil914.pdfapp.readaloud.resources.read_from_here
import io.github.nikhil914.pdfapp.readaloud.resources.read_selection
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.speech.Narrator
import io.github.nikhil914.pdfapp.speech.SpokenDocument
import org.jetbrains.compose.resources.stringResource

/** Reads the selected text, or on from it when it is one word, which is what holding a finger on the page selects. */
@Composable
fun ReadSelection(narrator: Narrator, document: SpokenDocument, session: ReaderSession) {
    val state by session.store.state.collectAsState()
    val selection = state.selection ?: return
    val word = state.content[selection.start.page]?.text?.wordAt(selection.start.index)
    val isWord = selection.start.page == selection.end.page && word == selection.start.index..selection.end.index
    IconAction(
        AppIcons.ReadAloud,
        stringResource(if (isWord) Res.string.read_from_here else Res.string.read_selection),
        {
            if (isWord) narrator.startAt(document, selection.start) else narrator.startSelection(document, selection)
            session.store.dispatch(ReaderAction.Select(null))
        },
    )
}
