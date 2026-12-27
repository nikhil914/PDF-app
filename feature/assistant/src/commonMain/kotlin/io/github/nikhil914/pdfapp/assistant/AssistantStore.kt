package io.github.nikhil914.pdfapp.assistant

import io.github.nikhil914.pdfapp.ai.AiChoice
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.asWritten
import io.github.nikhil914.pdfapp.assist.AnswerPart
import io.github.nikhil914.pdfapp.assist.AssistException
import io.github.nikhil914.pdfapp.assist.AssistProblem
import io.github.nikhil914.pdfapp.assist.AssistantDocument
import io.github.nikhil914.pdfapp.assist.Exchange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A question with as much of its answer as has arrived. */
data class Turn(
    val id: Int,
    val question: String,
    /** The pages to sum up, or null for a question. */
    val pages: IntRange? = null,
    /** Texts and sources only. */
    val answer: List<AnswerPart> = emptyList(),
    val pagesRead: List<Int> = emptyList(),
    val progress: AnswerPart.Progress? = null,
    val running: Boolean = true,
    val problem: AssistProblem? = null,
)

data class AssistantState(
    val visible: Boolean = false,
    val settingUp: Boolean = false,
    val turns: List<Turn> = emptyList(),
    /** Where the text of the document would go, while the user has yet to agree. */
    val consent: AiChoice? = null,
) {
    val running: Boolean get() = turns.lastOrNull()?.running == true
}

/**
 * The conversation about one open document. It is kept in memory only. [scope] must run on the UI
 * thread and end with the document.
 */
class AssistantStore(
    val connections: AiConnections,
    private val document: AssistantDocument,
    private val currentPage: () -> Int,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(AssistantState())

    /** Hosts the user let have this document. */
    private val allowed = HashSet<String>()
    private var job: Job? = null
    private var lastId = 0

    val state: StateFlow<AssistantState> = mutableState.asStateFlow()

    fun toggle() = mutableState.update { it.copy(visible = !it.visible) }

    fun setUp(open: Boolean) = mutableState.update { it.copy(settingUp = open) }

    fun ask(question: String) {
        if (question.isNotBlank()) begin(Turn(++lastId, question.trim()))
    }

    fun summarize(pages: IntRange) {
        if (pages.isEmpty() || pages.first < 0 || pages.last >= document.pageCount) return
        val label = when {
            pages.first == 0 && pages.last == document.pageCount - 1 -> "Summarize the document"
            pages.first == pages.last -> "Summarize page ${pages.first + 1}"
            else -> "Summarize pages ${pages.first + 1} to ${pages.last + 1}"
        }
        begin(Turn(++lastId, label, pages))
    }

    /** Lets the waiting question go to the service, for this document or [always]. */
    fun agree(always: Boolean) {
        val choice = state.value.consent ?: return
        val turn = state.value.turns.lastOrNull() ?: return
        // Kept apart, so that taking back the lasting permission counts for this document too.
        if (!always) allowed += choice.host
        mutableState.update { it.copy(consent = null) }
        run(turn, choice, trust = always)
    }

    fun decline() = mutableState.update { it.copy(consent = null, turns = it.turns.dropLast(1)) }

    /** Ends the answer where it is. */
    fun stop() {
        job?.cancel()
        if (state.value.consent != null) return decline()
        state.value.turns.lastOrNull()?.takeIf { it.running }?.let { end(it.id, AssistProblem.Stopped) }
    }

    fun clear() {
        job?.cancel()
        mutableState.update { it.copy(turns = emptyList(), consent = null) }
    }

    /**
     * Follows a change of the document's pages. [follow] gives the new place of a page, or null when
     * it is gone. With [forget] the conversation goes too, since it may quote what was removed.
     */
    fun documentChanged(pageCount: Int, forget: Boolean, follow: (Int) -> Int?) {
        if (forget) return clear()
        if ((0 until pageCount).all { follow(it) == it }) return
        val last = state.value.turns.lastOrNull()
        if (last?.running == true) {
            job?.cancel()
            mutableState.update { it.copy(consent = null) }
            end(last.id, AssistProblem.PagesChanged)
        }
        mutableState.update { state ->
            state.copy(
                turns = state.turns.map { turn ->
                    turn.copy(
                        answer = turn.answer.mapNotNull { part ->
                            if (part is AnswerPart.Source) follow(part.page)?.let(AnswerPart::Source) else part
                        },
                        pagesRead = turn.pagesRead.mapNotNull(follow),
                    )
                },
            )
        }
    }

    private fun begin(turn: Turn) {
        val choice = connections.settings.value.choice ?: return setUp(true)
        if (state.value.running) return
        val ask = !choice.staysHere && choice.host !in allowed && choice.host !in connections.settings.value.trustedHosts
        mutableState.update { it.copy(turns = it.turns + turn, consent = choice.takeIf { ask }) }
        if (!ask) run(turn, choice)
    }

    private fun run(turn: Turn, choice: AiChoice, trust: Boolean = false) {
        val history = state.value.turns.filter { it.id != turn.id && it.problem == null }
            .map { Exchange(it.question, it.answer.asWritten()) }
        job = scope.launch {
            try {
                if (trust) connections.trust(choice.host)
                val assistant = connections.assistant(choice)
                val answer = if (turn.pages != null) {
                    assistant.summarize(document, turn.pages)
                } else {
                    assistant.ask(document, turn.question, history, currentPage())
                }
                answer.collect { part -> change(turn.id) { it.with(part) } }
                end(turn.id, null)
            } catch (failure: AssistException) {
                end(turn.id, failure.problem)
            }
        }
    }

    private fun Turn.with(part: AnswerPart): Turn = when (part) {
        is AnswerPart.PagesRead -> copy(pagesRead = part.pages)
        is AnswerPart.Progress -> copy(progress = part)
        is AnswerPart.Source -> copy(answer = answer + part, progress = null)
        is AnswerPart.Text -> {
            val last = answer.lastOrNull()
            val joined = if (last is AnswerPart.Text) answer.dropLast(1) + AnswerPart.Text(last.text + part.text) else answer + part
            copy(answer = joined, progress = null)
        }
    }

    private fun end(id: Int, problem: AssistProblem?) = change(id) { it.copy(running = false, progress = null, problem = problem) }

    private fun change(id: Int, change: (Turn) -> Turn) = mutableState.update { state ->
        state.copy(turns = state.turns.map { if (it.id == id) change(it) else it })
    }
}
