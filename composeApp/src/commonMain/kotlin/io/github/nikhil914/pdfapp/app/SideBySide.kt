package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.ReaderSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/** A document on one side, or with [again] a second place in it. */
data class Side(val tab: DocumentTab, val again: Boolean = false) {
    val session: ReaderSession get() = tab.state.value.sessionAt(again)
}

/** Two documents, or two places in one, on screen together. */
data class SideBySide(
    /** On the left, or on top on a phone. */
    val first: Side,
    val second: Side,
    /** The bars and tools act on this one. */
    val secondInUse: Boolean,
    /** How much of the room the first one has, from 0 to 1. */
    val share: Float = 0.5f,
    /** Both scroll together. */
    val linked: Boolean = false,
    /** Whose place on screen this took. */
    internal val origin: DocumentTab = first.tab,
) {
    val sides: List<Side> get() = listOf(first, second)
    val inUse: Side get() = side(secondInUse)
    val other: Side get() = side(!secondInUse)

    fun side(second: Boolean): Side = if (second) this.second else first

    operator fun contains(tab: DocumentTab): Boolean = first.tab === tab || second.tab === tab
}

/** The tab's own session, or the second one when [again] is set and there is one. */
internal fun TabState.sessionAt(again: Boolean): ReaderSession = second?.takeIf { again } ?: session

/** Opens, changes and closes the side by side view. It stays as it is while another tab is shown. */
class SideBySideStore internal constructor(
    private val app: MutableStateFlow<AppState>,
    private val scope: CoroutineScope,
    private val files: Files,
    private val openLocation: (String) -> Unit,
) {
    /** A file on its way to a side; null stands for the side next to the document in use. */
    private var awaited: Pair<String, Boolean?>? = null

    /** Shows [tab] next to the document in use. That may be the same one, at another place. */
    fun open(tab: DocumentTab) {
        val current = app.value.active ?: return
        val stays = app.value.pair?.inUse ?: Side(current)
        change { SideBySide(stays, Side(tab, again = tab === current && !stays.again), secondInUse = false) }
    }

    /** Shows [tab] next to the document in use, or a file that is asked for when it is null. */
    fun start(tab: DocumentTab?) = if (tab == null) openFile() else open(tab)

    /** Shows [tab] on one side in place of what is there. */
    fun show(tab: DocumentTab, second: Boolean) = change { pair ->
        pair ?: return@change null
        val stays = pair.side(!second)
        val next = Side(tab, again = tab === stays.tab && !stays.again)
        if (second) pair.copy(second = next) else pair.copy(first = next)
    }

    /** Asks for a file and shows it on one side, or next to the document in use when [second] is null. */
    fun openFile(second: Boolean? = null) {
        scope.launch {
            val location = files.pickDocuments().firstOrNull() ?: return@launch
            val known = app.value.tabs.find { it.location == location }
            if (known != null) return@launch place(known, second)
            awaited = location to second
            openLocation(location)
        }
    }

    /** Takes in a tab that has just opened, if it was asked for here. */
    internal fun arrived(tab: DocumentTab): Boolean {
        val (location, second) = awaited ?: return false
        if (location != tab.location) return false
        awaited = null
        if (app.value.active == null) return false
        place(tab, second)
        return true
    }

    /** [location] could not be opened. */
    internal fun forget(location: String) {
        if (awaited?.first == location) awaited = null
    }

    private fun place(tab: DocumentTab, second: Boolean?) = if (second == null || app.value.pair == null) open(tab) else show(tab, second)

    fun swap() = app.update { state ->
        state.copy(sideBySide = state.sideBySide?.let { it.copy(first = it.second, second = it.first, secondInUse = !it.secondInUse, share = 1 - it.share) })
    }

    fun setShare(share: Float) = app.update { it.copy(sideBySide = it.sideBySide?.copy(share = share)) }

    fun link(linked: Boolean) = app.update { it.copy(sideBySide = it.sideBySide?.copy(linked = linked)) }

    /**
     * Makes a side the one that the bars and tools act on. False while something is drawn on the
     * other one: a hand that comes down here must not end a stroke there.
     */
    fun use(second: Boolean): Boolean {
        val pair = app.value.pair ?: return false
        if (pair.secondInUse == second) return true
        if (pair.inUse.tab.tools.isBusy) return false
        carry(pair.inUse, pair.other)
        app.update { it.copy(active = pair.other.tab, sideBySide = pair.copy(secondInUse = second)) }
        return true
    }

    /** Goes back to one document: what is left when the second or the first side is closed. All stay open in their tabs. */
    fun close(second: Boolean) {
        val pair = app.value.pair ?: return
        if (second == pair.secondInUse) use(!second)
        change { null }
    }

    /** Goes back to the document in use. */
    fun close() = change { null }

    /** The open panel, tool and questions go along, so that nothing around the pages jumps. */
    private fun carry(from: Side, to: Side) {
        val here = from.session.store
        val there = to.session.store
        there.dispatch(ReaderAction.ShowSidebar(here.state.value.sidebar))
        here.dispatch(ReaderAction.ShowSidebar(null))
        if (from.tab === to.tab) return
        val (tool, settings) = from.tab.tools.state.value.let { it.tool to it.settings }
        from.tab.tools.choose(null)
        to.tab.tools.change(settings)
        if (tool != null) to.tab.tools.choose(tool)
        val asked = from.tab.assistant ?: return
        val asks = to.tab.assistant ?: return
        if (asked.state.value.visible != asks.state.value.visible) {
            asked.toggle()
            asks.toggle()
        }
    }

    /** Sets what is shown, and opens or closes the second sessions that this calls for. */
    private fun change(next: (SideBySide?) -> SideBySide?) {
        scope.launch {
            val before = app.value.sideBySide
            val after = next(before)
            val closed = before?.sides.orEmpty().map { it.tab }.distinct().mapNotNull { release(it, after, before?.inUse) }
            val double = after?.takeIf { it.first.tab === it.second.tab }?.first?.tab
            if (double != null) double.views.withLock {
                double.mutableState.update { if (it.second == null) it.copy(second = it.session.secondView()) else it }
            }
            app.update { state ->
                when {
                    after == null -> state.copy(sideBySide = null)
                    // One of them was closed in the meantime.
                    after.sides.any { it.tab !in state.tabs } -> state
                    else -> state.copy(active = after.inUse.tab, settings = false, sideBySide = after.simplified())
                }
            }
            closed.forEach { it.close() }
        }
    }

    /** Leaves [tab] with one session when [after] shows it once at most, and returns the other one. */
    private suspend fun release(tab: DocumentTab, after: SideBySide?, inUse: Side?): ReaderSession? = tab.views.withLock {
        val views = tab.state.value
        val second = views.second ?: return@withLock null
        val kept = after?.sides.orEmpty().filter { it.tab === tab }
        if (kept.size == 2) return@withLock null
        val keepsSecond = (kept.singleOrNull() ?: inUse) == Side(tab, again = true)
        tab.mutableState.value = views.copy(session = if (keepsSecond) second else views.session, second = null)
        if (keepsSecond) views.session else second
    }

    /** A document that is there once has only its own session. */
    private fun SideBySide.simplified() = if (first.tab === second.tab) this else copy(first = Side(first.tab), second = Side(second.tab))
}
