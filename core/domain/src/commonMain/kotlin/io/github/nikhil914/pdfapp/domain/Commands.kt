package io.github.nikhil914.pdfapp.domain

/** A reversible change to a state of type [S]. */
interface Command<S> {
    val label: String

    fun apply(state: S): S

    fun revert(state: S): S

    /** Memory held only so that this command can be undone, when that is more than a trifle. */
    val retainedBytes: Long get() = 0

    /** A single command equal to this one followed by [next], or null to keep them apart. */
    fun mergeWith(next: Command<S>): Command<S>? = null
}

/**
 * An immutable undo and redo history around [state]. The oldest steps go once there are more than
 * [limit] or they hold more than [byteLimit]; the latest one always stays.
 */
class CommandStack<S> private constructor(
    val state: S,
    private val done: List<Command<S>>,
    private val undone: List<Command<S>>,
    private val limit: Int,
    private val byteLimit: Long,
    private val savedAt: Command<S>?,
    private val savedReachable: Boolean,
) {
    /** [saved] is false when [initial] is already different from what is stored. */
    constructor(initial: S, limit: Int = 200, byteLimit: Long = Long.MAX_VALUE, saved: Boolean = true) :
        this(initial, emptyList(), emptyList(), limit, byteLimit, null, saved) {
        require(limit > 0) { "limit must be positive" }
    }

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()

    /** The command [undo] would take back. */
    val lastDone: Command<S>? get() = done.lastOrNull()

    /** The command [redo] would bring back. */
    val nextUndone: Command<S>? get() = undone.lastOrNull()

    val undoLabel: String? get() = lastDone?.label
    val redoLabel: String? get() = nextUndone?.label

    val isModified: Boolean get() = !savedReachable || done.lastOrNull() !== savedAt

    fun execute(command: Command<S>): CommandStack<S> {
        val last = done.lastOrNull()
        // Merging into the saved command would hide the change from isModified.
        val merged = if (last != null && last !== savedAt) last.mergeWith(command) else null
        val history = if (merged != null) done.dropLast(1) + merged else done + command
        val trimmed = trim(history)
        val dropped = history.size > trimmed.size
        val savedLost = undone.any { it === savedAt } || (dropped && (savedAt == null || trimmed.none { it === savedAt }))
        return CommandStack(command.apply(state), trimmed, emptyList(), limit, byteLimit, savedAt, savedReachable && !savedLost)
    }

    fun undo(): CommandStack<S> {
        val command = done.lastOrNull() ?: return this
        return CommandStack(command.revert(state), done.dropLast(1), undone + command, limit, byteLimit, savedAt, savedReachable)
    }

    fun redo(): CommandStack<S> {
        val command = undone.lastOrNull() ?: return this
        return CommandStack(command.apply(state), done + command, undone.dropLast(1), limit, byteLimit, savedAt, savedReachable)
    }

    fun markSaved(): CommandStack<S> = CommandStack(state, done, undone, limit, byteLimit, done.lastOrNull(), true)

    private fun trim(history: List<Command<S>>): List<Command<S>> {
        var bytes = 0L
        val kept = history.asReversed().takeWhile { command ->
            bytes += command.retainedBytes
            bytes <= byteLimit
        }.size
        return history.takeLast(kept.coerceIn(1, limit))
    }
}
