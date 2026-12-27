package io.github.nikhil914.pdfapp.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.kite.Pkcs12Reader
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.SidebarTab
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Two documents on screen, on the real app with real files. */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class SideBySideTest {
    private class Device(val test: SkikoComposeUiTest) {
        lateinit var store: AppStore
        lateinit var files: FakeFiles
        lateinit var library: Library
        val back = BackStack()

        val state get() = store.state.value
        val pair get() = assertNotNull(state.pair)

        fun tab(name: String) = assertNotNull(state.tabs.find { it.name == name })

        fun until(what: String, condition: () -> Boolean) = test.waitUntil(what, 20_000, condition)

        private fun named(name: String) = (hasText(name) or hasContentDescription(name)) and hasClickAction()

        fun shows(name: String) = test.onAllNodes(named(name)).fetchSemanticsNodes().isNotEmpty()

        fun tap(name: String) {
            until("the button $name") { shows(name) }
            test.onAllNodes(named(name)).onLast().performClick()
            test.waitForIdle()
        }

        fun root() = test.onAllNodes(isRoot()).onFirst()

        fun open(name: String) {
            store.open(name)
            until("$name to open") { state.active?.name == name && tabReady(name) }
            test.waitForIdle()
        }

        private fun tabReady(name: String) = tab(name).editor.state.value.canAnnotate

        /** Shows [name] next to what is open, and waits for both to be there. */
        fun beside(name: String) {
            store.sideBySide.open(tab(name))
            until("both sides") { state.pair != null && pair.sides.all { it.session.viewport.size.width > 0 && it.session.store.state.value.content.isNotEmpty() } }
            test.waitForIdle()
        }

        /** Where the pages of a side are, worked out from the sizes that they were given. */
        fun area(second: Boolean): Rect {
            val screen = root().fetchSemanticsNode().size
            val one = pair.first.session.viewport.size
            val other = pair.second.session.viewport.size
            return if (one.width < screen.width * 0.9f) {
                if (second) Rect(Offset(screen.width - other.width, screen.height - other.height), other) else Rect(Offset(0f, screen.height - one.height), one)
            } else {
                if (second) Rect(Offset(0f, screen.height - other.height), other) else Rect(Offset.Zero, one)
            }
        }

        fun press(second: Boolean) {
            val at = area(second).center
            root().performTouchInput { click(at) }
            test.waitForIdle()
        }

        fun scroll(second: Boolean, by: Float) {
            val from = area(second).center + Offset(0f, by / 2)
            root().performTouchInput { swipe(from, from - Offset(0f, by), 400) }
            test.waitForIdle()
        }

        fun goBack() {
            assertTrue(back.goBack())
            test.waitForIdle()
        }

        fun capture(name: String) {
            // Pages are drawn on other threads.
            var last = -1
            var since = System.nanoTime()
            until("the pages") {
                val now = state.pair?.sides?.sumOf { it.session.images.revision } ?: state.active?.session?.images?.revision ?: 0
                if (now != last) since = System.nanoTime()
                last = now
                System.nanoTime() - since > 400_000_000
            }
            test.waitForIdle()
            val roots = test.onAllNodes(isRoot())
            val image = (if (roots.fetchSemanticsNodes().size > 1) roots.onLast() else roots.onFirst()).captureToImage()
            val folder = File("build/screenshots").apply { mkdirs() }
            val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
            folder.resolve("side-$name.png").writeBytes(assertNotNull(png).bytes)
        }
    }

    private fun phone(dark: Boolean = false, block: Device.() -> Unit) = device(Size(1080f, 2220f), 2.625f, dark, block)

    private fun tablet(block: Device.() -> Unit) = device(Size(1600f, 2400f), 2f, block = block)

    private fun window(dark: Boolean = false, block: Device.() -> Unit) = device(Size(1280f, 860f), 1f, dark, block)

    /** The store has one thread here too: what other threads work out waits for the clock of the test. */
    private fun device(size: Size, density: Float, dark: Boolean = false, block: Device.() -> Unit) =
        runSkikoComposeUiTest(size, Density(density), effectContext = StandardTestDispatcher()) {
            val device = Device(this)
            setContent {
                val scope = rememberCoroutineScope()
                val library = remember { Library(MemoryStorage()).also { device.library = it } }
                device.store = remember {
                    device.files = FakeFiles(hashMapOf(OLD to testPdf(20), NEW to testPdf(24), SHORT to testPdf(3)), ArrayDeque())
                    AppStore(
                        engine = PdfiumEngine(),
                        annotator = KiteAnnotator(),
                        editor = KitePageEditor(),
                        security = SecurityTools(KiteSecurity(), Pkcs12Reader, SignatureBook(MemoryStorage())),
                        library = library,
                        ai = null,
                        files = device.files,
                        drafts = Drafts(MemoryDrafts()),
                        toolbox = Toolbox(MemoryStorage(), "Ada", { 0L }, { "26 Dec 2026, 12:00" }),
                        scope = scope,
                        cacheBytes = 64L shl 20,
                        now = { 1L },
                        today = { "26 Dec 2026" },
                    )
                }
                CompositionLocalProvider(LocalSystemTheme provides if (dark) SystemTheme.Dark else SystemTheme.Light) {
                    App(device.store, library, onOpenUri = {}, onCopy = {}, back = device.back)
                }
            }
            waitForIdle()
            device.block()
        }

    @Test
    fun startsFromTheTabsInTwoTaps() = window {
        open(OLD)
        open(NEW)
        tap("Side by side view")
        capture("window-choices")
        tap(OLD)
        until("both sides") { state.pair != null }
        assertEquals(listOf(NEW, OLD), pair.sides.map { it.tab.name })
        assertEquals(tab(NEW), state.active)
        capture("window")
        tap("Leave side by side view")
        assertNull(state.pair)
        assertEquals(tab(NEW), state.active)
        assertEquals(2, state.tabs.size)
    }

    @Test
    fun startsFromTheMenuOfTheReaderOnAPhone() = phone {
        open(OLD)
        tap("More")
        tap("Side by side view…")
        capture("phone-choices")
        tap("This document, another place")
        until("both sides") { state.pair != null }
        assertEquals(tab(OLD), pair.first.tab)
        assertEquals(tab(OLD), pair.second.tab)
        val (above, below) = pair.sides.map { it.session.viewport }
        assertTrue(above !== below)
        capture("phone-same")
    }

    @Test
    fun eachSideScrollsAndZoomsByItself() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        val (left, right) = pair.sides.map { it.session.viewport }
        scroll(second = false, by = 300f)
        assertTrue(left.place.along > 0.2f)
        assertEquals(0f, right.place.along, 0.05f)
        right.zoomTo(2f)
        assertTrue(left.zoom < 1.5f)
        assertTrue(abs(left.size.width - right.size.width) < 2f, "the sides are not equally wide")
    }

    @Test
    fun bothScrollTogetherWhenLinked() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        val (left, right) = pair.sides.map { it.session.viewport }
        right.goTo(4)
        tap("Scroll both together")
        val apart = right.place.along - left.place.along
        scroll(second = false, by = 300f)
        assertTrue(left.place.along > 0.2f)
        assertEquals(apart, right.place.along - left.place.along, 0.01f)
        scroll(second = true, by = 300f)
        assertEquals(apart, right.place.along - left.place.along, 0.01f)
        capture("window-linked")
        tap("Scroll both together")
        val still = left.place
        scroll(second = true, by = 300f)
        assertEquals(still, left.place)
    }

    @Test
    fun toolsActOnTheSideInUse() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        tap("Mark up")
        tap("Pen")
        val at = area(second = true).center
        // The press that goes to the other side already draws there.
        root().performTouchInput { swipe(at, at + Offset(90f, 40f), 300) }
        until("the line") { tab(OLD).editor.state.value.annotations.items.size == 1 }
        assertTrue(pair.secondInUse)
        assertEquals(tab(OLD), state.active)
        assertEquals(Tool.Pen, tab(OLD).tools.state.value.tool)
        assertNull(tab(NEW).tools.state.value.tool)
        assertEquals(0, tab(NEW).editor.state.value.annotations.items.size)
        capture("window-marks")
    }

    @Test
    fun aHandOnTheOtherSideDoesNotEndAStroke() = tablet {
        open(OLD)
        open(NEW)
        beside(OLD)
        val pens = tab(NEW).tools.state.value.settings.copy(fontSize = 31f)
        tab(NEW).tools.change(pens)
        tap("Mark up")
        tap("Pen")
        val at = area(second = false).center
        val hand = area(second = true).center
        root().performTouchInput {
            down(0, at)
            moveBy(0, Offset(40f, 20f))
            down(1, hand)
            moveBy(0, Offset(40f, 20f))
            up(1)
            moveBy(0, Offset(40f, 20f))
            up(0)
        }
        until("the line") { tab(NEW).editor.state.value.annotations.items.size == 1 }
        assertFalse(pair.secondInUse)
        assertEquals(0, tab(OLD).editor.state.value.annotations.items.size)
        press(second = true)
        assertTrue(pair.secondInUse)
        assertEquals(Tool.Pen, tab(OLD).tools.state.value.tool)
        assertEquals(pens, tab(OLD).tools.state.value.settings, "the pen is another one here")
    }

    @Test
    fun backClosesThePanelBeforeTheToolsOnBothSides() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        for (second in listOf(false, true)) {
            press(second)
            tap("Mark up")
            tap("Contents")
            goBack()
            assertNull(pair.inUse.session.store.state.value.sidebar)
            assertTrue(store.toolbox.shown.value, "mark up went first")
            goBack()
            assertFalse(store.toolbox.shown.value)
        }
    }

    @Test
    fun searchAndPanelsFollowTheSideInUse() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        val (left, right) = pair.sides.map { it.session.store }
        tap("Find")
        left.dispatch(ReaderAction.Search(SearchQuery("lighthouse")))
        until("results") { left.state.value.search.hits.isNotEmpty() }
        val before = area(second = true).width
        press(second = true)
        assertEquals(SidebarTab.Search, right.state.value.sidebar)
        assertNull(left.state.value.sidebar)
        assertTrue(right.state.value.search.hits.isEmpty())
        assertEquals(before, area(second = true).width, "the pages jumped")
        capture("window-search")
    }

    @Test
    fun marksShowAtBothPlacesInADocument() = window {
        open(OLD)
        beside(OLD)
        val (one, other) = pair.sides.map { it.session }
        other.viewport.goTo(9)
        until("page 10") { other.store.state.value.currentPage == 9 }
        other.store.dispatch(ReaderAction.ToggleBookmark)
        until("the bookmark on both sides") { one.store.state.value.bookmarks == listOf(9) }
        other.viewport.goTo(0)
        test.waitForIdle()
        tap("Mark up")
        tap("Pen")
        val at = area(second = false).center
        root().performTouchInput { swipe(at, at + Offset(90f, 40f), 300) }
        until("the line") { tab(OLD).editor.state.value.annotations.items.size == 1 }
        capture("window-same")
    }

    @Test
    fun bothPlacesFollowAChangedFile() = window {
        open(OLD)
        beside(OLD)
        pair.second.session.viewport.goTo(9)
        until("page 10") { pair.second.session.store.state.value.currentPage == 9 }
        val (one, other) = pair.sides.map { it.session }
        store.organizers.open(tab(OLD))
        until("the organizer") { store.organizers.of(tab(OLD))?.store?.state?.value?.busy == null && store.organizers.of(tab(OLD)) != null }
        val organizer = store.organizers.of(tab(OLD))!!.store
        organizer.toggle(organizer.state.value.plan.pages[0].id)
        organizer.delete()
        tap("Done")
        until("new sessions") { pair.first.session !== one && pair.second.session !== other }
        test.waitForIdle()
        assertEquals(19, pair.second.session.viewport.pageCount)
        assertEquals(8, pair.second.session.viewport.currentPage)
        assertEquals(0, pair.first.session.viewport.currentPage)
        capture("window-changed")
    }

    @Test
    fun closingASideKeepsTheOther() = window {
        open(OLD)
        beside(OLD)
        pair.second.session.viewport.goTo(9)
        press(second = true)
        val kept = pair.second.session
        store.sideBySide.close(second = false)
        until("one document") { state.pair == null }
        test.waitForIdle()
        assertTrue(tab(OLD).session === kept, "went back to the other place")
        assertNull(tab(OLD).state.value.second)
        assertEquals(9, kept.viewport.currentPage)

        open(NEW)
        beside(OLD)
        tap("Close the side of $NEW")
        assertNull(state.pair)
        assertEquals(tab(OLD), state.active)
        assertEquals(2, state.tabs.size)
    }

    @Test
    fun closingATabLeavesTheView() = window {
        open(SHORT)
        open(OLD)
        open(NEW)
        beside(SHORT)
        store.close(tab(NEW))
        until("the tab to close") { state.tabs.size == 2 }
        assertNull(state.sideBySide)
        assertEquals(tab(SHORT), state.active)
        test.waitForIdle()
    }

    @Test
    fun remembersThePlaceInUse() = window {
        open(OLD)
        beside(OLD)
        press(second = true)
        pair.second.session.viewport.goTo(9)
        until("page 10") { pair.second.session.store.state.value.currentPage == 9 }
        store.close(tab(OLD))
        until("the place") { state.tabs.isEmpty() && library.find(OLD)?.page == 9 }
        test.waitForIdle()
        assertEquals(9, library.find(OLD)?.page)
    }

    @Test
    fun anotherTabLeavesTheViewForLater() = window {
        open(SHORT)
        open(OLD)
        open(NEW)
        beside(OLD)
        store.show(tab(SHORT))
        test.waitForIdle()
        assertNull(state.pair)
        store.show(tab(OLD))
        test.waitForIdle()
        assertTrue(pair.secondInUse)
        assertEquals(tab(OLD), state.active)
    }

    @Test
    fun aSideTakesAnotherDocumentOrAFile() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        files.chosen = listOf(SHORT)
        store.sideBySide.openFile(second = true)
        until("the file on the right") { state.pair?.second?.tab?.name == SHORT }
        assertEquals(NEW, pair.first.tab.name)
        assertEquals(3, state.tabs.size)
        store.sideBySide.show(tab(NEW), second = true)
        until("the same one twice") { pair.first.tab === pair.second.tab }
        test.waitForIdle()
        store.sideBySide.show(tab(OLD), second = false)
        until("two documents again") { pair.first.tab === tab(OLD) }
        test.waitForIdle()
        assertNull(tab(NEW).state.value.second)
    }

    @Test
    fun swapsSidesAndMovesTheDivider() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        val left = pair.first.session.viewport
        val width = left.size.width
        val grip = Offset(area(second = true).left - 6f, area(second = true).center.y)
        root().performTouchInput { swipe(grip, grip + Offset(200f, 0f), 300) }
        test.waitForIdle()
        assertEquals(width + 200f, left.size.width, 25f)
        capture("window-divider")
        tap("Swap sides")
        assertEquals(listOf(OLD, NEW), pair.sides.map { it.tab.name })
        assertEquals(tab(NEW), state.active)
        assertEquals(width + 200f, left.size.width, 25f)
    }

    @Test
    fun goesToTheOtherSideWithAKey() = window {
        open(OLD)
        open(NEW)
        beside(OLD)
        root().performKeyInput { pressKey(Key.F6) }
        test.waitForIdle()
        assertTrue(pair.secondInUse)
        root().performKeyInput { pressKey(Key.MoveEnd) }
        test.waitForIdle()
        assertEquals(19, pair.second.session.viewport.currentPage)
        assertEquals(0, pair.first.session.viewport.currentPage)
    }

    @Test
    fun backLeavesTheViewBeforeTheDocument() = phone {
        open(OLD)
        open(NEW)
        beside(OLD)
        press(second = true)
        assertEquals(tab(OLD), state.active)
        tap("Find")
        goBack()
        until("the search to close") { pair.inUse.session.store.state.value.sidebar == null }
        goBack()
        assertNull(state.pair)
        assertEquals(tab(OLD), state.active)
        goBack()
        assertNull(state.active)
        assertEquals(2, state.tabs.size)
    }

    @Test
    fun fitsAPhone() = phone {
        open(OLD)
        open(NEW)
        beside(OLD)
        val (above, below) = pair.sides.map { it.session.viewport }
        assertEquals(1080f, above.size.width)
        assertTrue(above.size.height - above.coveredTop > 550f, "no room above: ${above.size}")
        assertTrue(below.size.height - below.coveredBottom > 550f, "no room below: ${below.size}")
        capture("phone")
        tap(OLD)
        assertTrue(pair.secondInUse)
        capture("phone-below")
        tap("Mark up")
        tap("Highlight")
        capture("phone-marks")
        tap("Done")
        scroll(second = true, by = 400f)
        until("the bars to leave") { !shows("Find") }
        capture("phone-reading")
    }

    @Test
    fun fitsAPhoneInTheDark() = phone(dark = true) {
        open(OLD)
        open(NEW)
        beside(OLD)
        capture("phone-dark")
    }

    @Test
    fun fitsAPhoneOnItsSide() = device(Size(2220f, 1000f), 2.625f) {
        open(OLD)
        open(NEW)
        beside(OLD)
        assertTrue(pair.first.session.viewport.size.height > 400f, "too low: ${pair.first.session.viewport.size}")
        capture("phone-on-its-side")
    }

    @Test
    fun fitsATablet() = tablet {
        open(OLD)
        open(NEW)
        beside(OLD)
        capture("tablet")
        tap("Contents")
        capture("tablet-contents")
    }

    private companion object {
        const val OLD = "Contract draft.pdf"
        const val NEW = "Contract final.pdf"
        const val SHORT = "Letter.pdf"
    }
}
