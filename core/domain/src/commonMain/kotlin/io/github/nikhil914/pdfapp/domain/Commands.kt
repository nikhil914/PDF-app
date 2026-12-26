package io.github.nikhil914.pdfapp.domain

/** A reversible change to a state of type [S]. */
interface Command<S> {
    val label: String

    fun apply(state: S): S

    fun revert(state: S): S

    /** A single command equal to this one followed by [next], or null to keep them apart. */
    fun mergeWith(next: Command<S>): Command<S>? = null
}

/** An immutable undo and redo history around [state]. */
class CommandStack<S> private constructor(
    val state: S,
    private val done: List<Command<S>>,
    private val undone: List<Command<S>>,
    private val limit: Int,
    private val savedAt: Command<S>?,
    private val savedReachable: Boolean,
) {
    constructor(initial: S, limit: Int = 200) : this(initial, emptyList(), emptyList(), limit, null, true) {
        require(limit > 0) { "limit must be positive" }
    }

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    val undoLabel: String? get() = done.lastOrNull()?.label
    val redoLabel: String? get() = undone.lastOrNull()?.label

    val isModified: Boolean get() = !savedReachable || done.lastOrNull() !== savedAt

    fun execute(command: Command<S>): CommandStack<S> {
        val last = done.lastOrNull()
        // Merging into the saved command would hide the change from isModified.
        val merged = if (last != null && last !== savedAt) last.mergeWith(command) else null
        val history = if (merged != null) done.dropLast(1) + merged else done + command
        val trimmed = history.takeLast(limit)
        val dropped = history.size > trimmed.size
        val savedLost = undone.any { it === savedAt } || (dropped && (savedAt == null || trimmed.none { it === savedAt }))
        return CommandStack(command.apply(state), trimmed, emptyList(), limit, savedAt, savedReachable && !savedLost)
    }

    fun undo(): CommandStack<S> {
        val command = done.lastOrNull() ?: return this
        return CommandStack(command.revert(state), done.dropLast(1), undone + command, limit, savedAt, savedReachable)
    }

    fun redo(): CommandStack<S> {
        val command = undone.lastOrNull() ?: return this
        return CommandStack(command.apply(state), done + command, undone.dropLast(1), limit, savedAt, savedReachable)
    }

    fun markSaved(): CommandStack<S> = CommandStack(state, done, undone, limit, done.lastOrNull(), true)
}
