package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.domain.PageGeometry
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.PageText
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NarratorTest {
    private val engine = FakeEngine()
    private val storage = object : TextStorage {
        var text: String? = null

        override suspend fun read() = text

        override suspend fun write(text: String) {
            this.text = text
        }
    }
    private val report = FakeDocument(
        listOf("The boat left early.", "Nobody was awake to see it."),
        emptyList(),
        emptyList(),
        listOf("They came back with the evening tide.", "It was late."),
    )

    private fun test(block: suspend TestScope.(Narrator) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        block(Narrator(engine, storage, backgroundScope))
    }

    /** Reading a page is done on another thread. */
    private suspend fun until(what: String, condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(10_000) { while (!condition()) delay(2) }
        assertTrue(condition(), what)
    }

    private suspend fun Narrator.hears(text: String) = until("hears $text") { this@NarratorTest.engine.speaking == text && state.value.status == NarrationStatus.Speaking }

    @Test
    fun readsToTheEndAndPassesOverPictures() = test { narrator ->
        narrator.start(report, 0)
        narrator.hears("The boat left early.")
        assertEquals(0, narrator.state.value.page)
        assertEquals("en", narrator.state.value.language)
        engine.word(4)
        until("marks the word") { narrator.state.value.word == 4..7 }
        engine.finish()
        narrator.hears("Nobody was awake to see it.")
        assertNull(narrator.state.value.word)
        engine.finish()
        narrator.hears("They came back with the evening tide.")
        assertEquals(3, narrator.state.value.page)
        assertEquals(1..2, narrator.state.value.skipped)
        engine.finish()
        narrator.hears("It was late.")
        assertNull(narrator.state.value.skipped)
        engine.finish()
        until("off at the end") { !narrator.state.value.isOn }
        assertFalse(engine.output.isClaimed)
        assertTrue(engine.isReleased)
    }

    @Test
    fun pausesAndBeginsTheSentenceAgain() = test { narrator ->
        narrator.start(report, 0)
        narrator.hears("The boat left early.")
        engine.finish()
        narrator.hears("Nobody was awake to see it.")
        narrator.toggle()
        until("silent") { engine.speaking == null && !engine.output.isClaimed }
        assertEquals(NarrationStatus.Paused, narrator.state.value.status)
        assertEquals("Nobody was awake to see it.", narrator.state.value.sentence?.text)
        narrator.toggle()
        narrator.hears("Nobody was awake to see it.")
        narrator.stop()
        until("silent") { engine.speaking == null && !engine.output.isClaimed }
    }

    @Test
    fun stepsBackAndForthAcrossPages() = test { narrator ->
        narrator.start(report, 0)
        narrator.hears("The boat left early.")
        narrator.next()
        narrator.hears("Nobody was awake to see it.")
        narrator.next()
        narrator.hears("They came back with the evening tide.")
        narrator.previous()
        narrator.hears("Nobody was awake to see it.")
        narrator.pause()
        narrator.previous()
        until("moved while paused") { narrator.state.value.sentence?.text == "The boat left early." }
        assertNull(engine.speaking)
        narrator.previous()
        narrator.play()
        narrator.hears("The boat left early.")
    }

    @Test
    fun aCallInterruptsAndReadingGoesOnAfterIt() = test { narrator ->
        narrator.start(report, 0)
        narrator.hears("The boat left early.")
        engine.output.change(SoundChange.Interrupted)
        until("silent") { engine.speaking == null }
        assertEquals(NarrationStatus.Paused, narrator.state.value.status)
        assertTrue(engine.output.isClaimed)
        engine.output.change(SoundChange.Returned)
        narrator.hears("The boat left early.")

        engine.output.change(SoundChange.Interrupted)
        until("silent") { engine.speaking == null }
        narrator.pause()
        engine.output.change(SoundChange.Returned)
        assertEquals(NarrationStatus.Paused, narrator.state.value.status)

        narrator.play()
        narrator.hears("The boat left early.")
        engine.output.change(SoundChange.Lost)
        until("let go") { !engine.output.isClaimed }
        engine.output.change(SoundChange.Returned)
        assertEquals(NarrationStatus.Paused, narrator.state.value.status)
    }

    @Test
    fun doesNotTalkIntoACall() = test { narrator ->
        engine.output.isBusy = true
        narrator.start(report, 0)
        until("says so") { narrator.state.value.problem == NarrationProblem.SoundTaken }
        assertNull(engine.speaking)
        engine.output.isBusy = false
        narrator.play()
        narrator.hears("The boat left early.")
        assertNull(narrator.state.value.problem)
    }

    @Test
    fun saysWhatIsMissing() = test { narrator ->
        narrator.start(FakeDocument(emptyList(), emptyList()), 0)
        until("no text") { narrator.state.value.problem == NarrationProblem.NoText }

        narrator.start(FakeDocument(listOf("Это был длинный день, и никто не хотел идти домой пешком.")), 0)
        until("no Russian voice") { narrator.state.value.problem == NarrationProblem.NoVoiceFor("ru") }
        narrator.setVoice(engine.offered.last())
        narrator.play()
        until("uses the chosen voice") { engine.voice?.id == "fr" }

        engine.failure = "The voice has been removed."
        narrator.start(report, 0)
        until("failed") { narrator.state.value.problem == NarrationProblem.Failed("The voice has been removed.") }
        assertFalse(narrator.state.value.isPlaying)
    }

    @Test
    fun saysWhenVoicesNeedTheInternet() = test { narrator ->
        engine.offered = emptyList()
        narrator.start(report, 0)
        until("online voices only") { narrator.state.value.problem == NarrationProblem.NoVoice(onlineLeftOut = true) }
        engine.offered = VOICES
        narrator.play()
        narrator.hears("The boat left early.")
    }

    @Test
    fun choosesAndRemembersVoiceAndSpeed() = test { narrator ->
        narrator.start(report, 0)
        narrator.hears("The boat left early.")
        assertEquals("en-GB", engine.voice?.language)
        narrator.setSpeed(9f)
        until("faster") { engine.speed == Narrator.MAX_SPEED && engine.speaking != null }
        narrator.setVoice(VOICES.first())
        until("other voice") { engine.voice?.id == "en-1" && engine.speaking != null }

        val later = Narrator(engine, storage, backgroundScope)
        until("remembers") { later.settings.value == SpeechSettings(Narrator.MAX_SPEED, mapOf("en" to "en-1")) }
    }

    @Test
    fun readsOnlyTheSelection() = test { narrator ->
        val text = report.textOf(0)
        val from = text.indexOf("left")
        narrator.startSelection(report, TextSelection(TextPosition(0, from), TextPosition(0, from + "left early".lastIndex)))
        narrator.hears("left early")
        assertTrue(narrator.state.value.isSelection)
        engine.finish()
        until("off") { !narrator.state.value.isOn }
    }

    @Test
    fun startsAtAPlaceAndFollowsMovedPages() = test { narrator ->
        narrator.startAt(report, TextPosition(3, report.textOf(3).indexOf("late")))
        narrator.hears("It was late.")
        report.pages = report.pages.drop(2)
        narrator.documentChanged(report) { page -> (page - 2).takeIf { it >= 0 } }
        until("moved") { narrator.state.value.page == 1 && engine.speaking == "It was late." }
        narrator.previous()
        narrator.hears("They came back with the evening tide.")
        narrator.documentChanged(report) { null }
        assertFalse(narrator.state.value.isOn)
    }
}

private val VOICES = listOf(
    Voice("en-1", "Anna", "en-US"),
    Voice("en-2", "Brian", "en-GB"),
    Voice("de", "Clara", "de-GB", standard = true),
    Voice("fr", "Denis", "fr-FR"),
)

private class FakeEngine : SpeechEngine {
    class Output : SoundOutput {
        var isBusy = false
        var isClaimed = false
        private var listener: (SoundChange) -> Unit = {}

        fun change(change: SoundChange) = listener(change)

        override fun claim(onChange: (SoundChange) -> Unit): Boolean {
            if (isBusy) return false
            listener = onChange
            isClaimed = true
            return true
        }

        override fun release() {
            isClaimed = false
        }
    }

    val output = Output()
    var offered = VOICES
    var failure: String? = null
    var speaking: String? = null
    var voice: Voice? = null
    var speed = 0f
    var isReleased = false
    private var next = CompletableDeferred<Int?>()

    override val sound get() = output

    override suspend fun voices() = VoiceList(offered, onlineLeftOut = true)

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = flow {
        failure?.let { throw SpeechException(it) }
        check(speaking == null) { "two sentences at once" }
        next = CompletableDeferred()
        this@FakeEngine.voice = voice
        this@FakeEngine.speed = speed
        speaking = text
        try {
            while (true) emit(next.await().also { next = CompletableDeferred() } ?: break)
        } finally {
            speaking = null
        }
    }

    fun word(at: Int) = next.complete(at)

    fun finish() = next.complete(null)

    override fun release() {
        isReleased = true
    }
}

/** Pages of lines, each of which is a paragraph. */
private class FakeDocument(vararg lines: List<String>) : SpokenDocument {
    var pages = lines.toList()

    override val name = "Report.pdf"
    override val pageCount get() = pages.size

    fun textOf(page: Int) = pages[page].joinToString("\n")

    override suspend fun page(page: Int): SpeechPage {
        val boxes = pages[page].flatMapIndexed { row, line ->
            val base = 700f - row * 40
            val letters = line.indices.map { PdfRect(72f + it * 6, base, 78f + it * 6, base + 10) }
            if (row == 0) letters else listOf(null) + letters
        }
        assertNotNull(pages.getOrNull(page))
        return SpeechPage(PageText(textOf(page), boxes), PageGeometry(PdfRect(0f, 0f, 595f, 842f), PageRotation.None))
    }
}
