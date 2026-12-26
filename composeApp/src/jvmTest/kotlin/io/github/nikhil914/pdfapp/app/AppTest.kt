package io.github.nikhil914.pdfapp.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.SidebarTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryStorage(var text: String? = null) : TextStorage {
    override suspend fun read() = text

    override suspend fun write(text: String) {
        this.text = text
    }
}

/** Drives the real app and the real engine, drawing off screen. */
@OptIn(ExperimentalComposeUiApi::class)
class AppTest {
    private class Harness(scope: CoroutineScope, storage: TextStorage, width: Int, height: Int, density: Float) {
        val library = Library(storage)
        val files = HashMap<String, ByteArray>()
        val copied = ArrayList<String>()
        val opened = ArrayList<String>()
        val store = AppStore(
            engine = PdfiumEngine(),
            library = library,
            files = { location -> PdfFile(location, files[location] ?: throw FileReadException("$location is no longer there.")) },
            scope = scope,
            cacheBytes = CACHE,
            now = { 1L },
        )
        val scene = ImageComposeScene(width, height, Density(density), scope.coroutineContext) {
            App(store, library, onPick = {}, onOpenUri = opened::add, onCopy = copied::add)
        }
        private var time = 0L

        val session get() = assertNotNull(store.state.value.active).session

        fun frame(): Image {
            time += 16_000_000
            return scene.render(time)
        }

        suspend fun until(what: String, condition: () -> Boolean) {
            try {
                withTimeout(20_000) {
                    while (!condition()) {
                        frame().close()
                        delay(5)
                    }
                }
            } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
                throw AssertionError("Timed out waiting for: $what", failure)
            }
        }

        /** Runs frames until drawing has settled. */
        suspend fun settle() {
            var last = -1
            var still = 0
            withTimeout(20_000) {
                while (still < 15) {
                    frame().close()
                    delay(10)
                    val revision = store.state.value.active?.session?.images?.revision ?: 0
                    still = if (revision == last) still + 1 else 0
                    last = revision
                }
            }
        }

        suspend fun capture(name: String): Bitmap {
            settle()
            val image = frame()
            val folder = File("build/screenshots").apply { mkdirs() }
            folder.resolve("$name.png").writeBytes(assertNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
            return Bitmap.makeFromImage(image)
        }

        suspend fun open(name: String) {
            store.open(name)
            until("$name to open") { store.state.value.active?.name == name }
            settle()
        }

        fun close() = scene.close()
    }

    private fun run(
        storage: TextStorage = MemoryStorage(),
        width: Int = 1280,
        height: Int = 860,
        density: Float = 1f,
        block: suspend Harness.() -> Unit,
    ) = runBlocking {
        val job = Job(coroutineContext[Job])
        val harness = Harness(CoroutineScope(coroutineContext + job), storage, width, height, density)
        try {
            harness.block()
            harness.store.shutDown()
        } finally {
            harness.close()
            job.cancel()
        }
    }

    /** Screen position of a point given in page points from the top left of the page. */
    private fun Harness.onScreen(page: Int, x: Float, y: Float): Offset {
        val viewport = session.viewport
        val rect = assertNotNull(viewport.layout.placement(page)).rect
        val origin = Offset(scene.width() - viewport.size.width, scene.height() - viewport.size.height)
        return origin + Offset(rect.left + x * viewport.scale, rect.top + y * viewport.scale) - viewport.offset
    }

    private fun ImageComposeScene.width() = constraints.maxWidth.toFloat()

    private fun ImageComposeScene.height() = constraints.maxHeight.toFloat()

    private fun ImageComposeScene.press(type: PointerEventType, at: Offset, down: Boolean) = sendPointerEvent(
        eventType = type,
        position = at,
        buttons = PointerButtons(isPrimaryPressed = down),
        button = if (type == PointerEventType.Move) null else PointerButton.Primary,
    )

    private fun Bitmap.count(matches: (red: Int, green: Int, blue: Int) -> Boolean): Int {
        var found = 0
        for (y in 0 until height step 2) for (x in 0 until width step 2) {
            val color = getColor(x, y)
            if (matches(color shr 16 and 255, color shr 8 and 255, color and 255)) found++
        }
        return found
    }

    @Test
    fun readsSearchesAndCopies() = run {
        files["Survey.pdf"] = testPdf(20)
        capture("library")
        open("Survey.pdf")
        until("the outline") { session.store.state.value.outline.size == 12 }
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Outline))
        capture("reader-outline")
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Pages))
        capture("reader-pages")

        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))
        session.store.dispatch(ReaderAction.Search(SearchQuery("lighthouse")))
        until("the search to finish") { !session.store.state.value.search.running }
        assertEquals(19 * 8 + 2, session.store.state.value.search.hits.size)
        val found = capture("reader-search")
        assertTrue(found.count { r, g, b -> r > 200 && g in 100..230 && b < 130 } > 100, "search hits are not highlighted")
        session.store.dispatch(ReaderAction.ShowSidebar(null))
        session.store.dispatch(ReaderAction.Search(SearchQuery("")))
        session.viewport.goTo(0)
        settle()

        // The first body line starts 72 points in and its baseline is at 842 - 690 = 152.
        scene.press(PointerEventType.Move, onScreen(0, 74f, 148f), down = false)
        scene.press(PointerEventType.Press, onScreen(0, 74f, 148f), down = true)
        for (x in listOf(100f, 200f, 560f)) {
            scene.press(PointerEventType.Move, onScreen(0, x, 148f), down = true)
            frame().close()
        }
        scene.press(PointerEventType.Release, onScreen(0, 560f, 148f), down = false)
        assertEquals(
            "The survey crew left the harbour at first light and followed the coast north.",
            session.store.selectedText().trim(),
        )
        capture("reader-selection")
    }

    @Test
    fun followsLinksAndRefusesUnsafeOnes() = run {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        fun click(at: Offset) {
            scene.press(PointerEventType.Move, at, down = false)
            scene.press(PointerEventType.Press, at, down = true)
            scene.press(PointerEventType.Release, at, down = false)
        }
        session.viewport.scrollBy(Offset(0f, 1200f))
        settle()
        click(onScreen(0, 200f, 842f - 62f))
        until("the web link") { opened.isNotEmpty() }
        assertEquals(listOf("https://example.com/"), opened)
        delay(600)
        click(onScreen(0, 100f, 842f - 62f))
        until("the page link") { session.viewport.currentPage == 2 }
        assertTrue(isSafeLink("HTTPS://example.com"))
        assertTrue(!isSafeLink("file:///etc/passwd") && !isSafeLink("javascript:alert(1)") && !isSafeLink("notes.exe"))
    }

    @Test
    fun wheelScrollsAndControlWheelZooms() = run {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        val centre = Offset(640f, 500f)
        val top = session.viewport.offset.y
        repeat(5) { scene.sendPointerEvent(PointerEventType.Scroll, centre, scrollDelta = Offset(0f, 3f)) }
        until("the page to scroll") { session.viewport.offset.y > top + 50 }
        val zoom = session.viewport.zoom
        scene.sendPointerEvent(
            PointerEventType.Scroll,
            centre,
            scrollDelta = Offset(0f, -1f),
            keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true),
        )
        assertEquals(zoom * 1.12f, session.viewport.zoom, 0.001f)
        session.viewport.zoomTo(8f)
        capture("reader-800-percent")
    }

    @Test
    fun readingModesRecolourThePageButNotPictures() = run {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        session.viewport.goTo(1)
        val red = { r: Int, g: Int, b: Int -> abs(r - 0xE0) < 24 && abs(g - 0x40) < 40 && abs(b - 0x40) < 40 }
        val expected = capture("mode-light").count(red)
        assertTrue(expected > 500, "the picture is missing")
        for (mode in listOf(ReadingMode.Sepia, ReadingMode.Dark, ReadingMode.SmartInvert)) {
            session.store.dispatch(ReaderAction.SetReadingMode(mode))
            val shot = capture("mode-${mode.name.lowercase()}")
            when (mode) {
                ReadingMode.Dark -> assertTrue(shot.count { r, g, b -> r < 60 && g < 60 && b < 60 } > 20_000)
                ReadingMode.SmartInvert -> {
                    assertTrue(shot.count { r, g, b -> r < 30 && g < 30 && b < 30 } > 20_000)
                    assertTrue(abs(shot.count(red) - expected) < expected / 10, "the picture was inverted")
                }
                else -> Unit
            }
        }
    }

    @Test
    fun layoutsAndPhoneWidth() = run(width = 1080, height = 2200, density = 2.6f) {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        capture("phone")
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Outline))
        capture("phone-outline")
        session.store.dispatch(ReaderAction.ShowSidebar(null))
        for (mode in LayoutMode.entries) {
            val layout = session.store.state.value.layout
            session.store.dispatch(ReaderAction.SetLayout(layout.copy(mode = mode)))
            capture("phone-${mode.name.lowercase()}")
            assertEquals(mode, session.viewport.options.mode)
        }
    }

    @Test
    fun remembersPageBookmarksAndSettings() {
        val storage = MemoryStorage()
        val bytes = testPdf(20)
        run(storage) {
            files["Survey.pdf"] = bytes
            open("Survey.pdf")
            session.viewport.goTo(7)
            until("page 8") { session.store.state.value.currentPage == 7 }
            session.store.dispatch(ReaderAction.ToggleBookmark)
            session.store.dispatch(ReaderAction.SetReadingMode(ReadingMode.Sepia))
            settle()
        }
        run(storage) {
            files["Survey.pdf"] = bytes
            open("Survey.pdf")
            val state = session.store.state.value
            assertEquals(7, session.viewport.currentPage)
            assertEquals(listOf(7), state.bookmarks)
            assertEquals(ReadingMode.Sepia, state.readingMode)
        }
    }

    @Test
    fun tabsCloseAndMissingFilesAreReported() = run {
        files["One.pdf"] = testPdf(3)
        files["Two.pdf"] = testPdf(4)
        open("One.pdf")
        open("Two.pdf")
        store.open("One.pdf")
        assertEquals("One.pdf", store.state.value.active?.name)
        assertEquals(2, store.state.value.tabs.size)
        store.close(store.state.value.tabs.first())
        assertEquals("Two.pdf", store.state.value.active?.name)
        store.open("Gone.pdf")
        until("the error") { store.state.value.error != null }
        assertEquals("Gone.pdf is no longer there.", store.state.value.error)
        store.dismissError()
        files["Text.pdf"] = "not a pdf".toByteArray()
        store.open("Text.pdf")
        until("the error") { store.state.value.error != null }
        assertEquals(1, store.state.value.tabs.size)
        assertNull(store.state.value.password)
    }

    @Test
    fun scrollingThreeHundredPagesDoesNotGrowMemory() = run {
        files["Long.pdf"] = testPdf(300)
        open("Long.pdf")
        suspend fun pass() {
            for (page in 0 until 300) {
                session.viewport.goTo(page)
                repeat(3) {
                    frame().close()
                    delay(2)
                }
                assertTrue(session.images.bytes <= CACHE, "cache over budget at page $page")
            }
            settle()
        }
        pass()
        val first = residentMegabytes()
        repeat(2) { pass() }
        val last = residentMegabytes()
        println("Resident memory after one pass $first MB, after three $last MB")
        assertTrue(last - first < 150, "grew from $first MB to $last MB")
    }

    private fun residentMegabytes(): Long {
        repeat(3) {
            System.gc()
            Thread.sleep(100)
        }
        val status = File("/proc/self/status")
        if (!status.exists()) return 0
        return status.readLines().first { it.startsWith("VmRSS") }.filter(Char::isDigit).toLong() / 1024
    }

    private companion object {
        const val CACHE = 64L shl 20
    }
}
