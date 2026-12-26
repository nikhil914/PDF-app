package io.github.nikhil914.pdfapp.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/** What the back button or gesture closes. What was put on last goes first. */
class BackStack {
    internal class Entry(val enabled: State<Boolean>, val action: State<() -> Unit>)

    private val entries = mutableStateListOf<Entry>()

    /** False when nothing is left to close, so that going back may leave the app. */
    val enabled: Boolean get() = entries.any { it.enabled.value }

    /** Closes the topmost thing. False when there was none. */
    fun goBack(): Boolean {
        val top = entries.lastOrNull { it.enabled.value } ?: return false
        top.action.value()
        return true
    }

    internal fun add(entry: Entry) {
        entries += entry
    }

    internal fun remove(entry: Entry) {
        entries -= entry
    }
}

val LocalBackStack = staticCompositionLocalOf { BackStack() }

/** Runs [action] when the user goes back while [enabled]. A later call in the same screen goes before an earlier one. */
@Composable
fun OnBack(enabled: Boolean = true, action: () -> Unit) {
    val stack = LocalBackStack.current
    val isEnabled = rememberUpdatedState(enabled)
    val latest = rememberUpdatedState(action)
    val entry = remember { BackStack.Entry(isEnabled, latest) }
    DisposableEffect(stack) {
        stack.add(entry)
        onDispose { stack.remove(entry) }
    }
}
