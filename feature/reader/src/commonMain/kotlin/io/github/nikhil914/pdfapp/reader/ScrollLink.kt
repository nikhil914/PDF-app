package io.github.nikhil914.pdfapp.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** Lets two documents scroll together and stay as far apart as they are now, counted in pages. */
class ScrollLink(private val first: Viewport, private val second: Viewport) {
    private var known = first.place to second.place
    private var distance = known.second - known.first
    private var leader: Viewport? = null

    /** Moves the other one after either has moved. */
    fun follow() {
        val now = first.place to second.place
        val moved = if (now.first != known.first) first else if (now.second != known.second) second else return
        if (moved !== leader) {
            // The one that followed may have stopped at the end of its document. It goes on from where it is.
            distance = known.second - known.first
            leader = moved
        }
        if (moved === first) second.goTo(now.first + distance) else first.goTo(now.second - distance)
        known = first.place to second.place
    }
}

@Composable
internal fun LinkedScrolling(first: Viewport, second: Viewport) = LaunchedEffect(first, second) {
    snapshotFlow { first.size.isEmpty() || second.size.isEmpty() }.first { !it }
    val link = ScrollLink(first, second)
    snapshotFlow { first.place to second.place }.collect { link.follow() }
}
