package io.github.nikhil914.pdfapp.readaloud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.ReaderSession
import io.github.nikhil914.pdfapp.speech.Narration
import io.github.nikhil914.pdfapp.speech.Narrator
import io.github.nikhil914.pdfapp.speech.Sentence
import io.github.nikhil914.pdfapp.speech.SpokenDocument

/** Marks the sentence and the word being read. Lies over [page] and is as large as it. */
@Composable
fun BoxScope.SpokenMarks(narrator: Narrator, document: SpokenDocument, session: ReaderSession, page: Int, mapper: CoordinateMapper) {
    val now by narrator.state.collectAsState()
    val sentence = now.sentence?.takeIf { now.document === document } ?: return
    val reader by session.store.state.collectAsState()
    val text = reader.content[page]?.text ?: return
    // The colours of the page are chosen apart from those of the app.
    val color = if (reader.readingMode == ReadingMode.Dark || reader.readingMode == ReadingMode.SmartInvert) ON_DARK else ON_PAPER
    val lines = remember(sentence, text) { text.rects(sentence, page) }
    val word = remember(sentence, text, now.word) { now.word?.let { text.rects(sentence, page, it) }.orEmpty() }
    if (lines.isEmpty()) return
    Canvas(Modifier.matchParentSize()) {
        for (line in lines) mark(mapper.toView(line), color.copy(alpha = SENTENCE_ALPHA))
        for (part in word) mark(mapper.toView(part), color.copy(alpha = WORD_ALPHA))
    }
}

private fun DrawScope.mark(rect: ViewRect, color: Color) {
    val margin = 1.dp.toPx()
    drawRoundRect(
        color,
        Offset(rect.left - margin, rect.top - margin),
        Size(rect.width + 2 * margin, rect.height + 2 * margin),
        CornerRadius(2.dp.toPx()),
    )
}

private fun PageText.rects(sentence: Sentence, page: Int, range: IntRange = sentence.text.indices): List<PdfRect> =
    sentence.stretches(range)[page].orEmpty().flatMap(::rects)

/** Keeps what is read on screen until the user looks elsewhere, and again once they are back. */
class SpeechFollower internal constructor(private val session: ReaderSession) {
    private class Spot(val page: Int, val rect: PdfRect)

    private var spot by mutableStateOf<Spot?>(null)

    /** What is read is out of sight. */
    val isAway: Boolean by derivedStateOf { spot?.let { !isInView(it) } ?: false }

    fun goBack() {
        spot?.let(::show)
    }

    /** @param leads the reading began here, so it is shown from its first word on */
    internal fun moveTo(page: Int, rect: PdfRect, leads: Boolean) {
        val before = spot
        val next = Spot(page, rect)
        val follows = if (before == null) leads || isInView(next) else isInView(before)
        spot = next
        if (follows) show(next)
    }

    internal fun forget() {
        spot = null
    }

    private fun show(spot: Spot) {
        val geometry = session.store.state.value.content[spot.page]?.geometry ?: return session.viewport.goTo(spot.page)
        session.viewport.reveal(spot.page, CoordinateMapper(geometry, session.viewport.scale).toView(spot.rect))
    }

    private fun isInView(spot: Spot): Boolean {
        val shown = session.visiblePages().find { it.page == spot.page } ?: return false
        val rect = shown.mapper.toView(spot.rect)
        val viewport = session.viewport
        val middle = shown.corner.y + (rect.top + rect.bottom) / 2
        return middle > viewport.coveredTop && middle < viewport.size.height - viewport.coveredBottom
    }
}

/** @param leads false for the other one of two places in [document], which stays where it is until the reading gets there */
@Composable
fun rememberSpeechFollower(narrator: Narrator, document: SpokenDocument, session: ReaderSession, leads: Boolean = true): SpeechFollower {
    val follower = remember(session) { SpeechFollower(session) }
    Follow(follower, narrator, document, session, leads)
    return follower
}

/** By itself, because it runs again with every word. */
@Composable
private fun Follow(follower: SpeechFollower, narrator: Narrator, document: SpokenDocument, session: ReaderSession, leads: Boolean) {
    val now by narrator.state.collectAsState()
    val reader by session.store.state.collectAsState()
    val target = now.takeIf { it.document === document }?.let { target(it) }
    val text = target?.let { reader.content[it.page]?.text }
    val isRead = now.document === document
    LaunchedEffect(follower, isRead) { if (!isRead) follower.forget() }
    LaunchedEffect(follower, target, text) {
        if (target == null) return@LaunchedEffect
        if (text == null) {
            session.store.dispatch(ReaderAction.NeedContent(listOf(target.page)))
        } else {
            text.rects(target.range).firstOrNull()?.let { follower.moveTo(target.page, it, leads) }
        }
    }
}

private data class Target(val page: Int, val range: IntRange)

/** The word being read, or the beginning of the sentence. */
private fun target(now: Narration): Target? {
    val sentence = now.sentence ?: return null
    val (page, ranges) = sentence.stretches(now.word ?: sentence.text.indices).entries.firstOrNull() ?: return null
    return Target(page, ranges.first())
}

private val ON_PAPER = Color(0xFFE0592A)
private val ON_DARK = Color(0xFFFFB59A)
private const val SENTENCE_ALPHA = 0.2f
private const val WORD_ALPHA = 0.4f
