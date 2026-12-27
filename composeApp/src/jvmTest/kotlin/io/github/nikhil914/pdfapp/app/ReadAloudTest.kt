package io.github.nikhil914.pdfapp.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.kite.Pkcs12Reader
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import io.github.nikhil914.pdfapp.speech.NarrationStatus
import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Speaks without a sound and at the pace of the test. */
private class SilentVoices(private val offered: List<Voice>) : SpeechEngine {
    private var steps = Channel<Int>(Channel.UNLIMITED)
    var speaking: String? = null
        private set
    var speed = 0f
        private set

    override val openVoiceSettings = {}

    override suspend fun voices() = VoiceList(offered, onlineLeftOut = true)

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = flow {
        steps = Channel(Channel.UNLIMITED)
        this@SilentVoices.speed = speed
        speaking = text
        try {
            for (at in steps) emit(at)
        } finally {
            speaking = null
        }
    }

    fun word(at: Int) = steps.trySend(at)

    fun finish() = steps.close()
}

/** Reading aloud on the real app with a real document. */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class ReadAloudTest {
    private class Device(val test: SkikoComposeUiTest, val voices: SilentVoices) {
        lateinit var store: AppStore

        val narrator get() = assertNotNull(store.narrator)
        val now get() = narrator.state.value
        val session get() = assertNotNull(store.state.value.active).session

        fun until(what: String, condition: () -> Boolean) = test.waitUntil(what, 20_000, condition)

        private fun named(name: String) = (hasText(name) or hasContentDescription(name)) and hasClickAction()

        fun shows(matcher: SemanticsMatcher) = test.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

        fun shows(name: String) = shows(named(name))

        fun tap(name: String) {
            until("the button $name") { shows(name) }
            test.onAllNodes(named(name)).onLast().performClick()
            test.waitForIdle()
        }

        fun hears(what: String, condition: (String) -> Boolean = { it.startsWith(what) }) {
            until("to hear $what") { now.status == NarrationStatus.Speaking && voices.speaking?.let(condition) == true }
            test.waitForIdle()
        }

        fun finishSentence() {
            val before = now.sentence
            voices.finish()
            until("the next sentence") { now.sentence !== before && (voices.speaking != null || !now.isOn) }
        }

        fun scroll(from: Float, to: Float) {
            test.onAllNodes(isRoot()).onFirst().performTouchInput {
                swipe(Offset(width / 2f, height * from), Offset(width / 2f, height * to), 300)
            }
            test.waitForIdle()
        }

        fun capture(name: String): Bitmap {
            // Pages are drawn on other threads.
            var last = -1
            var since = System.nanoTime()
            until("the pages") {
                val drawn = store.state.value.active?.session?.images?.revision ?: 0
                if (drawn != last) since = System.nanoTime()
                last = drawn
                System.nanoTime() - since > 400_000_000
            }
            test.waitForIdle()
            val roots = test.onAllNodes(isRoot())
            val image = (if (roots.fetchSemanticsNodes().size > 1) roots.onLast() else roots.onFirst()).captureToImage()
            val folder = File("build/screenshots").apply { mkdirs() }
            val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
            folder.resolve("aloud-$name.png").writeBytes(assertNotNull(png).bytes)
            return image.asSkiaBitmap()
        }

        /** How many pixels have the colour of a marked sentence on white paper. */
        fun Bitmap.marks(): Int {
            var found = 0
            for (y in 0 until height) for (x in 0 until width) {
                val color = getColor(x, y)
                if (abs((color shr 16 and 255) - 249) <= 2 && abs((color shr 8 and 255) - 222) <= 2 && abs((color and 255) - 212) <= 2) found++
            }
            return found
        }
    }

    private fun phone(dark: Boolean = false, voices: List<Voice> = VOICES, block: Device.() -> Unit) =
        device(Size(1080f, 2220f), 2.625f, dark, voices, block)

    private fun device(size: Size, density: Float, dark: Boolean = false, voices: List<Voice> = VOICES, block: Device.() -> Unit) =
        runSkikoComposeUiTest(size, Density(density)) {
            val device = Device(this, SilentVoices(voices))
            setContent {
                val scope = rememberCoroutineScope()
                val library = remember { Library(MemoryStorage()) }
                device.store = remember {
                    AppStore(
                        engine = PdfiumEngine(),
                        annotator = KiteAnnotator(),
                        editor = KitePageEditor(),
                        security = SecurityTools(KiteSecurity(), Pkcs12Reader, SignatureBook(MemoryStorage())),
                        library = library,
                        ai = null,
                        files = FakeFiles(hashMapOf(NAME to testPdf(12), "Other.pdf" to testPdf(1)), ArrayDeque()),
                        drafts = Drafts(MemoryDrafts()),
                        toolbox = Toolbox(MemoryStorage(), "Ada", { 0L }, { "26 Dec 2026, 12:00" }),
                        scope = scope,
                        cacheBytes = 64L shl 20,
                        now = { 1L },
                        today = { "26 Dec 2026" },
                        speech = SpeechTools(device.voices, MemoryStorage()),
                    )
                }
                CompositionLocalProvider(LocalSystemTheme provides if (dark) SystemTheme.Dark else SystemTheme.Light) {
                    App(device.store, library, onOpenUri = {}, onCopy = {})
                }
            }
            waitForIdle()
            device.store.open(NAME)
            device.until("the document") {
                val tab = device.store.state.value.active
                tab != null && tab.editor.state.value.canAnnotate && tab.session.store.state.value.content[0] != null
            }
            waitForIdle()
            device.block()
        }

    @Test
    fun readsFromThePageOnScreen() = phone {
        tap("More")
        tap("Read aloud")
        hears("Chapter 1")
        finishSentence()
        hears("The survey crew")
        voices.word("The survey crew left the ".length)
        until("the word") { now.word?.let { now.sentence?.text?.substring(it) } == "harbour" }
        assertTrue(capture("phone").marks() > 1_000, "the sentence is not marked")

        tap("Pause")
        until("silence") { voices.speaking == null && now.status == NarrationStatus.Paused }
        tap("Next sentence")
        until("the next sentence") { now.sentence?.text?.startsWith("By noon") == true }
        tap("Play")
        hears("By noon")
        tap("Previous sentence")
        hears("The survey crew")

        tap("Voice and speed")
        until("the voices") { shows("Anna") || shows(hasText("Anna")) }
        capture("phone-voices")
        tap("Faster")
        until("a faster voice") { voices.speed == 1.1f }
        assertFalse(shows(hasText("Clara")), "voices for other languages are listed at once")
        tap("Voices for other languages")
        until("all voices") { shows(hasText("Clara")) }
    }

    @Test
    fun turnsThePagesUntilTheUserLooksElsewhere() = phone {
        narrator.start(assertNotNull(store.state.value.active).spoken, 0)
        hears("Chapter 1")
        while (now.page == 0) finishSentence()
        until("the second page") { session.viewport.currentPage == 1 }
        capture("phone-second-page")

        repeat(3) { scroll(0.7f, 0.2f) }
        until("the way back") { shows("Back to page 2") }
        val place = session.viewport.offset
        repeat(2) { finishSentence() }
        test.waitForIdle()
        assertEquals(place, session.viewport.offset, "the page was pulled away from the user")
        capture("phone-away")
        tap("Back to page 2")
        until("the place that is read") { !shows("Back to page 2") }
        finishSentence()
        test.waitForIdle()
        assertFalse(shows("Back to page 2"))
    }

    @Test
    fun readsASelectionOrOnFromAWord() = phone {
        val text = session.store.state.value.content.getValue(0).text
        val word = text.wordAt(text.text.indexOf("lighthouse"))
        session.store.dispatch(ReaderAction.Select(TextSelection(TextPosition(0, word.first), TextPosition(0, word.last))))
        until("the bar beside the word") { shows("Read aloud from here") }
        capture("phone-selection")
        tap("Read aloud from here")
        hears("By noon")
        assertEquals(null, session.store.state.value.selection)
        finishSentence()
        hears("Each reading")

        val from = text.text.indexOf("harbour")
        session.store.dispatch(ReaderAction.Select(TextSelection(TextPosition(0, from), TextPosition(0, from + "harbour at first light".lastIndex))))
        tap("Read the selection aloud")
        hears("harbour at first light") { it == "harbour at first light" }
        voices.finish()
        until("the end of the selection") { !now.isOn }
        assertFalse(shows("Stop reading"))
    }

    @Test
    fun goesOnBehindOtherScreens() = phone(dark = true) {
        narrator.start(assertNotNull(store.state.value.active).spoken, 2)
        hears("Chapter 3")
        capture("phone-dark")
        store.show(null)
        until("the controls on the start page") { shows("Back to page 3") }
        capture("phone-home")
        store.open("Other.pdf")
        until("the other document") { store.state.value.active?.name == "Other.pdf" }
        tap("Back to page 3")
        until("the document that is read") { store.state.value.active?.name == NAME }
        store.close(assertNotNull(store.state.value.active))
        until("silence with the document closed") { !now.isOn && voices.speaking == null }
    }

    @Test
    fun saysWhatIsMissing() = phone(voices = emptyList()) {
        tap("More")
        tap("Read aloud")
        until("the reason") { shows("Add voices") }
        capture("phone-no-voice")
        assertTrue(shows("Play"))
        tap("Stop reading")
        until("the bar to go") { !shows("Stop reading") }
    }

    @Test
    fun hasAButtonWhereThereIsRoom() = device(Size(1280f, 860f), 1f) {
        tap("Read aloud")
        hears("Chapter 1")
        repeat(2) { finishSentence() }
        voices.word(3)
        until("the word") { now.word != null }
        assertTrue(capture("wide").marks() > 1_000, "the sentence is not marked")
        tap("Voice and speed")
        capture("wide-voices")
    }

    @Test
    fun leavesTheOtherPlaceInTheDocumentAlone() = device(Size(1280f, 860f), 1f) {
        val tab = assertNotNull(store.state.value.active)
        store.sideBySide.open(tab)
        until("both places") { store.state.value.pair?.sides?.all { it.session.viewport.size.width > 0 } == true }
        val (one, other) = assertNotNull(store.state.value.pair).sides.map { it.session.viewport }
        other.goTo(8)
        tap("Read aloud")
        hears("Chapter 1")
        finishSentence()
        test.waitForIdle()
        for (second in listOf(true, false, true)) {
            store.sideBySide.use(second)
            test.waitForIdle()
            assertEquals(8, other.currentPage)
            assertEquals(0, one.currentPage)
        }
        assertTrue(shows("Back to page 1"))
    }

    private companion object {
        const val NAME = "Coast survey 2026.pdf"
        val VOICES = listOf(
            Voice("1", "Anna", "en-GB", standard = true),
            Voice("2", "Brian", "en-US"),
            Voice("3", "Clara", "de-DE"),
            Voice("4", "Denis", "fr-FR"),
        )
    }
}
