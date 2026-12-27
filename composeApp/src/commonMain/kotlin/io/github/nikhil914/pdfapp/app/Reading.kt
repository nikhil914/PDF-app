package io.github.nikhil914.pdfapp.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.engine.RenderPriority
import io.github.nikhil914.pdfapp.readaloud.PlayerBar
import io.github.nikhil914.pdfapp.readaloud.rememberSpeechFollower
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.speech.Narrator
import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechPage
import io.github.nikhil914.pdfapp.speech.SpokenDocument

/** @param storage keeps the speed and the chosen voices */
class SpeechTools(val engine: SpeechEngine, val storage: TextStorage)

/** What is read aloud of a tab: its document as it is on screen, with changes that are not saved yet. */
internal class SpokenTab(val tab: DocumentTab) : SpokenDocument {
    override val name get() = tab.name
    override val pageCount get() = tab.pageCount

    /** Text recognised in a picture of a page belongs here too, for pages that have none of their own. */
    override suspend fun page(page: Int): SpeechPage? {
        while (true) {
            val session = tab.session
            val text = session.store.pageText(page, RenderPriority.Background)
            val geometry = text?.let { session.store.pageGeometry(page) }
            // A changed file closes the old one, which then has no text to give.
            if (tab.session !== session) continue
            return geometry?.let { SpeechPage(text, it) }
        }
    }
}

/** Reads [tab] from the page that [session] shows, or stops when it is being read. */
internal fun Narrator.toggle(tab: DocumentTab, session: ReaderSession) =
    if (state.value.document === tab.spoken) stop() else start(tab.spoken, session.store.state.value.currentPage)

/** Whether [tab], or any document when it is null, is being read. Does not change with every word. */
@Composable
internal fun Narrator.isReading(tab: DocumentTab? = null): Boolean {
    val now = state.collectAsState()
    return remember(this, tab) { derivedStateOf { now.value.isOn && (tab == null || now.value.document === tab.spoken) } }.value
}

/** The controls below the pages of [tab], which need not be what is read. */
@Composable
internal fun PlayerOver(narrator: Narrator, tab: DocumentTab, session: ReaderSession, store: AppStore) {
    val follower = rememberSpeechFollower(narrator, tab.spoken, session)
    if (narrator.isReading(tab)) {
        PlayerBar(narrator, isHere = true, follower.isAway, follower::goBack)
    } else {
        PlayerElsewhere(narrator, store)
    }
}

/** The controls where the document that is read is not on screen. */
@Composable
internal fun PlayerElsewhere(narrator: Narrator, store: AppStore) = PlayerBar(
    narrator,
    isHere = false,
    isAway = true,
    onShow = { (narrator.state.value.document as? SpokenTab)?.let { store.show(it.tab) } },
)
