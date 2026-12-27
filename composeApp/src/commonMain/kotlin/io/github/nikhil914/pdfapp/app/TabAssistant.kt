package io.github.nikhil914.pdfapp.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.assist.AssistantDocument
import io.github.nikhil914.pdfapp.assistant.AssistantPanel
import io.github.nikhil914.pdfapp.assistant.AssistantStore
import io.github.nikhil914.pdfapp.designsystem.OnBack
import io.github.nikhil914.pdfapp.engine.RenderPriority
import io.github.nikhil914.pdfapp.reader.ReaderSession
import kotlinx.coroutines.CoroutineScope

/** @param shown the place in [tab] that is on screen */
internal fun assistantFor(tab: DocumentTab, connections: AiConnections, scope: CoroutineScope, shown: () -> ReaderSession) =
    AssistantStore(connections, TabText(tab), { shown().store.state.value.currentPage }, scope)

/** The text of a tab's document as it is on screen, kept so that each question does not read it again. */
private class TabText(private val tab: DocumentTab) : AssistantDocument {
    private var source: ReaderSession? = null
    private val known = HashMap<Int, String>()

    override val name get() = tab.name
    override val pageCount get() = tab.pageCount

    override suspend fun text(page: Int): String {
        while (true) {
            val session = tab.session
            if (source !== session) {
                known.clear()
                source = session
            }
            known[page]?.let { return it }
            val text = session.store.pageText(page, RenderPriority.Background)?.text
            // A changed file closes the old one, which then has no text to give.
            if (tab.session !== session) continue
            return text.orEmpty().also { known[page] = it }
        }
    }
}

@Composable
internal fun TabAssistantPanel(
    assistant: AssistantStore,
    tab: DocumentTab,
    session: ReaderSession,
    coversPages: Boolean,
    onCopy: (String) -> Unit,
    onOpenUri: (String) -> Unit,
    modifier: Modifier,
) {
    val reader by session.store.state.collectAsState()
    // The sidebar opens over this panel.
    OnBack(reader.sidebar == null, assistant::toggle)
    AssistantPanel(
        assistant,
        tab.name,
        reader.pageCount,
        reader.currentPage,
        onPage = {
            session.viewport.goTo(it)
            if (coversPages) assistant.toggle()
        },
        onCopy = onCopy,
        onOpenUri = onOpenUri,
        modifier = modifier,
    )
}
