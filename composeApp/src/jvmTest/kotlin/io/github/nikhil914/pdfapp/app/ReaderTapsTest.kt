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
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.PdfColor
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.kite.Pkcs12Reader
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Counts the taps that everyday work takes, on the real app with real documents. */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class ReaderTapsTest {
    private class Device(val test: SkikoComposeUiTest) {
        lateinit var store: AppStore
        val shared = ArrayList<String>()
        var taps = 0
            private set

        val tab get() = assertNotNull(store.state.value.active)
        val session get() = tab.session
        val reader get() = session.store.state.value

        fun until(what: String, condition: () -> Boolean) = test.waitUntil(what, 20_000, condition)

        private fun named(name: String) = (hasText(name) or hasContentDescription(name)) and hasClickAction()

        fun shows(matcher: SemanticsMatcher) = test.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

        fun shows(name: String) = shows(named(name))

        fun tap(name: String) {
            until("the button $name") { shows(name) }
            test.onAllNodes(named(name)).onLast().performClick()
            test.waitForIdle()
            taps++
        }

        /** Counts what [block] taps from here on. */
        fun count(block: () -> Unit): Int {
            taps = 0
            block()
            return taps
        }

        fun page() = test.onAllNodes(isRoot()).onFirst()

        /** Where a point of the first page is, given in page points from its top left. The canvas ends at the lower right. */
        fun onScreen(x: Float, y: Float): Offset {
            val viewport = session.viewport
            val rect = assertNotNull(viewport.layout.placement(0)).rect
            val root = page().fetchSemanticsNode().size
            val origin = Offset(root.width - viewport.size.width, root.height - viewport.size.height)
            return origin + Offset(rect.left + x * viewport.scale, rect.top + y * viewport.scale) - viewport.offset
        }

        fun draw(from: Offset, to: Offset) {
            page().performTouchInput { swipe(from, to, 300) }
            test.waitForIdle()
        }

        /** Taps beside the sheet, above it. */
        fun closeSheet() {
            val roots = test.onAllNodes(isRoot())
            val open = roots.fetchSemanticsNodes().size
            roots.onLast().performTouchInput { click(Offset(width / 2f, 60f)) }
            until("the sheet to close") { roots.fetchSemanticsNodes().size < open }
        }

        fun capture(name: String) {
            // Pages are drawn on other threads.
            var last = -1
            var since = System.nanoTime()
            until("the pages") {
                val now = session.images.revision
                if (now != last) since = System.nanoTime()
                last = now
                System.nanoTime() - since > 400_000_000
            }
            test.waitForIdle()
            val roots = test.onAllNodes(isRoot())
            val image = (if (roots.fetchSemanticsNodes().size > 1) roots.onLast() else roots.onFirst()).captureToImage()
            val folder = File("build/screenshots").apply { mkdirs() }
            val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
            folder.resolve("$name.png").writeBytes(assertNotNull(png).bytes)
        }
    }

    private fun phone(dark: Boolean = false, block: Device.() -> Unit) = device(Size(1080f, 2220f), 2.625f, dark, block)

    private fun device(size: Size, density: Float, dark: Boolean = false, block: Device.() -> Unit) =
        runSkikoComposeUiTest(size, Density(density)) {
            val device = Device(this)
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
                        ai = AiConnections(MemoryStorage(), MemorySecrets(), FakeModel(), canRunHere = true),
                        files = FakeFiles(hashMapOf("Coast survey 2026.pdf" to testPdf(40)), ArrayDeque()),
                        drafts = Drafts(MemoryDrafts()),
                        toolbox = Toolbox(MemoryStorage(), "Ada", { 0L }, { "26 Dec 2026, 12:00" }),
                        scope = scope,
                        cacheBytes = 64L shl 20,
                        now = { 1L },
                        today = { "26 Dec 2026" },
                    )
                }
                CompositionLocalProvider(LocalSystemTheme provides if (dark) SystemTheme.Dark else SystemTheme.Light) {
                    App(
                        device.store,
                        library,
                        onOpenUri = {},
                        onCopy = {},
                        actions = listOf(TabAction("Share…", AppIcons.Share) { device.shared += it.name }),
                    )
                }
            }
            waitForIdle()
            device.store.open("Coast survey 2026.pdf")
            device.until("the document") {
                val tab = device.store.state.value.active
                tab != null && tab.editor.state.value.canEdit && tab.security.state.value.canChange &&
                    tab.session.store.state.value.content[0] != null && tab.session.store.state.value.outline.isNotEmpty()
            }
            waitForIdle()
            device.block()
        }

    @Test
    fun findingAWordTakesOneTap() = phone {
        assertEquals(1, count { tap("Find") })
        test.onNode(hasSetTextAction()).assertIsFocused()
        test.onNode(hasSetTextAction()).performTextInput("lighthouse")
        until("the results") { reader.search.hits.isNotEmpty() && !reader.search.running }
        capture("reader-phone-find")
        tap("Show all results")
        capture("reader-phone-results")
        tap("Back")
        until("the search to close") { reader.sidebar == null }
        assertTrue(reader.search.hits.isEmpty(), "results stay marked after the search")
    }

    @Test
    fun highlightingSelectedTextTakesOneTap() = phone {
        page().performTouchInput { longClick(onScreen(120f, 148f)) }
        until("the selection") { reader.selection != null }
        until("its buttons") { shows("Highlight yellow") }
        capture("reader-phone-selection")
        assertEquals(1, count { tap("Highlight green") })
        until("the highlight") { tab.editor.state.value.annotations.items.size == 1 }
        assertTrue(tab.editor.state.value.annotations.items.single().shape is AnnotationShape.Markup)
        assertEquals(null, reader.selection)
    }

    @Test
    fun signingAndSharingTakeTwoTaps() = phone {
        assertTrue(count { tap("Sign") } <= 2)
        assertEquals(SecurityDialog.Signatures, tab.security.state.value.dialog)
        tab.security.show(null)
        test.waitForIdle()
        assertEquals(2, count { tap("More"); tap("Share…") })
        assertEquals(listOf("Coast survey 2026.pdf"), shared)
    }

    @Test
    fun theLookChangesWithPictures() = phone {
        capture("reader-phone")
        tap("Display")
        capture("reader-phone-display")
        tap("Sepia")
        until("sepia") { reader.readingMode == ReadingMode.Sepia }
    }

    @Test
    fun zoomAndLayoutLeaveTheirSheetOpen() = phone {
        session.viewport.goTo(8)
        tap("Display")
        fun now() = "sheet ${shows("Sepia")} bars ${shows("Find")} ${shows("Contents")} zoom ${session.viewport.zoom} y ${session.viewport.offset.y} top ${session.viewport.coveredTop} roots " +
            test.onAllNodes(isRoot()).fetchSemanticsNodes().map { it.boundsInRoot } + " button " + test.onAllNodes(hasContentDescription("Zoom in")).fetchSemanticsNodes().map { it.boundsInRoot }
        val seen = mutableListOf(now())
        session.viewport.zoomIn()
        test.waitForIdle()
        seen += "zoomIn(): " + now()
        for (choice in listOf("Two pages", "Scroll", "Zoom in")) {
            if (shows(choice)) tap(choice)
            test.waitForIdle()
            seen += "$choice: " + now()
        }
        error(seen.joinToString("\n"))
    }

    @Test
    fun choosingAChapterClosesTheContents() = phone {
        tap("Contents")
        capture("reader-phone-contents")
        tap("Chapter 5")
        until("page 5") { session.viewport.currentPage == 4 && reader.sidebar == null }
        test.waitForIdle()
        assertTrue(shows("Find") && shows("Contents"), "the bars left with the contents")
        tap("More")
        tap("Go to page…")
        test.onNode(hasSetTextAction()).performTextInput("9")
        tap("Go")
        until("page 9") { session.viewport.currentPage == 8 }
        test.waitForIdle()
        assertTrue(shows("Find") && shows("Contents"), "the bars left on the way to another page")
    }

    @Test
    fun barsLeaveWhileReadingAndComeBackOnATap() = phone {
        val top = onScreen(0f, 0f).y
        assertTrue(top >= session.viewport.coveredTop, "the first page starts under the bar")
        page().performTouchInput { swipe(Offset(width / 2f, height * 0.7f), Offset(width / 2f, height * 0.3f), 300) }
        until("the bars to leave") { !shows("Find") && !shows("Contents") }
        capture("reader-phone-reading")
        page().performTouchInput { click(Offset(width / 2f, height / 2f)) }
        until("the bars to return") { shows("Find") && shows("Contents") }
    }

    @Test
    fun theBarsFollowTheDarkTheme() = phone(dark = true) {
        capture("reader-phone-dark")
        tap("Display")
        capture("reader-phone-display-dark")
    }

    @Test
    fun markingUpKeepsTheMainToolsInReach() = phone {
        tap("Mark up")
        for (name in listOf("Highlight", "Pen", "Eraser", "Text", "Note", "All tools", "Undo", "Redo", "Done")) assertTrue(shows(name), "$name is missing")
        capture("mark-phone")
        tap("Pen")
        tap("Red")
        draw(onScreen(100f, 400f), onScreen(260f, 440f))
        until("the line") { tab.editor.state.value.annotations.items.size == 1 }
        assertEquals(PdfColor(0xD32F2F), tab.editor.state.value.annotations.items.single().style.color)
        capture("mark-phone-pen")
        tap("Style")
        capture("mark-phone-style")
        tap("Purple")
        closeSheet()
        assertEquals(PdfColor(0x7B3FB5), tab.tools.state.value.settings.recentColors.first())
        assertTrue(shows("Purple"), "the colour used last is not beside the tools")
        tap("Undo: Draw")
        until("the undo") { tab.editor.state.value.annotations.items.isEmpty() }
        tap("All tools")
        capture("mark-phone-tools")
        tap("Arrow")
        assertEquals(Tool.Arrow, tab.tools.state.value.tool)
        tap("Done")
        until("the reader's own bars") { shows("Contents") && !shows("Pen") }
        assertEquals(null, tab.tools.state.value.tool)
    }

    @Test
    fun aNewSignatureTakesThreeTapsAndASavedOneToo() = phone {
        val taps = count {
            tap("Sign")
            capture("sign-phone-new")
            val pad = test.onNode(hasContentDescription("Draw your signature here"))
            pad.performTouchInput { swipe(Offset(width * 0.2f, height * 0.7f), Offset(width * 0.5f, height * 0.3f), 200) }
            pad.performTouchInput { swipe(Offset(width * 0.5f, height * 0.3f), Offset(width * 0.8f, height * 0.6f), 200) }
            tap("Place on the page")
            until("the signature on the page") { tab.security.state.value.placing?.placement != null }
            capture("sign-phone-placing")
            tap("Place")
        }
        assertEquals(3, taps)
        until("the signature") { tab.editor.state.value.isModified && shows("Save") }
        capture("sign-phone-done")

        assertEquals(3, count {
            tap("Sign")
            capture("sign-phone-saved")
            tap("Place on the page")
            until("the signature on the page") { tab.security.state.value.placing?.placement != null }
            tap("Place")
        })
        until("the second signature") { tab.security.state.value.let { !it.working && it.placing == null } }
    }

    @Test
    fun aSignatureIsDraggedAndStretched() = phone {
        tab.security.startPlacing(SignatureArt.Ink(listOf(listOf(InkPoint(2f, 20f), InkPoint(60f, 2f), InkPoint(118f, 22f))), 120f, 24f, 2f, 0))
        fun rect() = tab.security.state.value.placing?.placement?.rect
        until("a place in the middle") { rect() != null }
        val start = rect()!!
        test.waitForIdle()
        val corner = test.onNode(hasContentDescription("Change the size of the signature"))
        corner.performTouchInput { swipe(center, center + Offset(200f, 0f), 200) }
        val wider = rect()!!
        assertTrue(wider.width > start.width * 1.2f, "the corner did not stretch it")
        assertEquals(start.width / start.height, wider.width / wider.height, 0.01f)
        tap("Cancel")
        assertEquals(null, tab.security.state.value.placing)
    }

    @Test
    fun marksAndSignsInAWindow() = device(Size(1280f, 860f), 1f) {
        tap("Mark up")
        tap("Highlight")
        capture("mark-window")
        tap("Style")
        capture("mark-window-style")
        tap("Pink")
        test.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(5f, height - 5f)) }
        test.waitForIdle()
        tap("All tools")
        capture("mark-window-tools")
        tap("Box")
        tap("Done")
        tap("Sign")
        capture("sign-window")
    }

    @Test
    fun marksAndSignsInTheDark() = phone(dark = true) {
        tap("Mark up")
        tap("Highlight")
        capture("mark-phone-dark")
        tap("Done")
        tap("Sign")
        capture("sign-phone-dark")
    }

    @Test
    fun everythingFitsATablet() = device(Size(1200f, 1600f), 1.5f) {
        capture("reader-tablet")
        for (name in listOf("Contents", "Find", "Mark up", "Sign", "Pages", "Display", "More")) assertTrue(shows(name), "$name is missing")
        tap("Mark up")
        capture("mark-tablet")
        for (name in listOf("Highlight", "Pen", "Eraser", "Text", "Note", "All tools", "Undo", "Redo", "Done")) assertTrue(shows(name), "$name is missing")
    }

    @Test
    fun aPhoneOnItsSideLeavesThePageItsRoom() = device(Size(2220f, 1080f), 2.625f) {
        capture("reader-phone-side")
        assertTrue(!shows("Start page"), "the tabs take room from the page")
        page().performTouchInput { swipe(Offset(width / 2f, height * 0.7f), Offset(width / 2f, height * 0.3f), 300) }
        until("the bars to leave") { !shows("Find") && !shows("Contents") }
        capture("reader-phone-side-reading")
    }

    @Test
    fun everythingFitsAWindow() = device(Size(1280f, 860f), 1f) {
        tap("Contents")
        capture("reader-window")
        tap("Display")
        capture("reader-window-display")
    }
}
