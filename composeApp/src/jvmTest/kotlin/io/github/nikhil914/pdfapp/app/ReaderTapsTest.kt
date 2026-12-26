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
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.editing.Drafts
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
    fun choosingAChapterClosesTheContents() = phone {
        tap("Contents")
        capture("reader-phone-contents")
        tap("Chapter 5")
        until("page 5") { session.viewport.currentPage == 4 && reader.sidebar == null }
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
    fun everythingFitsATablet() = device(Size(1200f, 1600f), 1.5f) {
        capture("reader-tablet")
        for (name in listOf("Contents", "Find", "Mark up", "Sign", "Pages", "Display", "More")) assertTrue(shows(name), "$name is missing")
    }

    @Test
    fun everythingFitsAWindow() = device(Size(1280f, 860f), 1f) {
        tap("Contents")
        capture("reader-window")
        tap("Display")
        capture("reader-window-display")
    }
}
