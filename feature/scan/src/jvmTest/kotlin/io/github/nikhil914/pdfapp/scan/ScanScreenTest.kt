package io.github.nikhil914.pdfapp.scan

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.designsystem.LocalBackStack
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Uses the real screen on real pictures, drawing off screen. */
@OptIn(ExperimentalTestApi::class)
class ScanScreenTest {
    private class Screen(val test: SkikoComposeUiTest, val store: ScanStore, val host: FakeHost, val back: BackStack) {
        val state get() = store.state.value

        fun until(what: String, condition: () -> Boolean) = test.waitUntil(what, 20_000, condition)

        fun tap(text: String) = test.onNode(hasText(text) and hasClickAction()).performClick()

        fun press(label: String) = test.onNodeWithContentDescription(label).performClick()

        fun shows(text: String) = test.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

        fun goBack() {
            test.waitForIdle()
            test.runOnIdle { back.goBack() }
            test.waitForIdle()
        }

        fun add(vararg photos: ByteArray) {
            val before = state.pages.size
            host.next = photos.map { Shot(it) }
            store.start()
            store.addPhotos()
            until("the pages") { state.pages.size == before + photos.size && state.work == null }
        }

        /** Pictures are worked out in the background, so the screen has to stay as it is for a while. */
        fun capture(name: String) {
            var last: ByteArray? = null
            repeat(40) {
                test.waitForIdle()
                val image = test.onAllNodes(isRoot()).onLast().captureToImage()
                val png = assertNotNull(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)).bytes
                val settled = last?.contentEquals(png) == true
                last = png
                if (settled && it > 6) return save(name, png)
                Thread.sleep(60)
            }
            save(name, checkNotNull(last))
        }

        private fun save(name: String, png: ByteArray) = File("build/screenshots").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    }

    private fun screen(
        width: Float = 412f,
        height: Float = 860f,
        dark: Boolean = false,
        camera: Boolean = false,
        block: Screen.() -> Unit,
    ) = runSkikoComposeUiTest(Size(width * 1.5f, height * 1.5f), Density(1.5f)) {
        val thread = Executors.newSingleThreadExecutor()
        val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
        val host = FakeHost(camera)
        val back = BackStack()
        val store = ScanStore(host, KitePageEditor(), MemoryDrafts(), scope)
        setContent { CompositionLocalProvider(LocalBackStack provides back) { PdfAppTheme(dark) { ScanScreen(store) } } }
        try {
            Screen(this, store, host, back).block()
        } finally {
            scope.cancel()
            thread.shutdown()
        }
    }

    private val tilted = Photos.jpeg()
    private val receipt = Photos.jpeg(Quad(Corner(0.3f, 0.05f), Corner(0.68f, 0.07f), Corner(0.7f, 0.95f), Corner(0.28f, 0.93f)))

    @Test
    fun anEmptyScanOffersBothWays() = screen(camera = true) {
        store.start()
        until("the empty scan") { state.open }
        capture("scan-empty")
        tap("Use the camera")
        until("the camera") { host.asked == 2 }
        tap("Choose photos")
        until("the photos") { host.asked == 3 }
        press("Close the scan")
        until("the scan to close") { !state.open }
    }

    @Test
    fun aPageIsCleanedUp() = screen {
        add(tilted, receipt)
        capture("scan-pages")
        press("Page 1")
        until("the page") { shows("Page 1 of 2") }
        capture("scan-page")
        tap("Grey")
        until("the filter") { state.pages[0].filter == ScanFilter.Grey }
        tap("Use on all pages")
        until("the filter everywhere") { state.pages.all { it.filter == ScanFilter.Grey } }
        tap("Turn")
        until("the turn") { state.pages[0].quarterTurns == 1 }
        press("Next page")
        until("the next page") { shows("Page 2 of 2") }
        test.onNodeWithContentDescription("Next page").assertIsNotEnabled()
        tap("Delete")
        until("all pages") { shows("Page 2 is deleted.") }
        tap("Undo")
        until("both pages") { state.pages.size == 2 }
        tap("Save PDF")
        until("the file") { host.saved.size == 1 && !state.open }
    }

    @Test
    fun cornersAreDragged() = screen {
        add(tilted)
        press("Page 1")
        tap("Corners")
        until("the photo") { test.onAllNodes(hasContentDescription("Top left corner")).fetchSemanticsNodes().isNotEmpty() }
        val before = state.pages.single().sheet
        val corner = test.onNodeWithContentDescription("Top left corner")
        corner.assertHeightIsAtLeast(TouchTarget)
        corner.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(12f, 16f)) }
        }
        capture("scan-corners")
        corner.performTouchInput { up() }
        goBack()
        assertEquals(before, state.pages.single().sheet, "going back must not keep the change")
        tap("Corners")
        until("the photo") { test.onAllNodes(hasContentDescription("Top left corner")).fetchSemanticsNodes().isNotEmpty() }
        test.onNodeWithContentDescription("Top left corner").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(12f, 16f)) }
            up()
        }
        tap("Done")
        until("the change") { state.pages.single().sheet != before }
        val after = state.pages.single().sheet
        assertTrue(after.topLeft.x > before.topLeft.x + 0.05f && after.topLeft.y > before.topLeft.y + 0.03f, "${before.topLeft} became ${after.topLeft}")
        assertEquals(before.bottomRight, after.bottomRight)
    }

    @Test
    fun pagesAreDraggedOrMovedFromTheMenu() = screen(width = 900f, height = 600f) {
        add(tilted, receipt, tilted)
        val (first, second, third) = state.pages.map { it.id }
        test.onNodeWithContentDescription("Page 1").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(30f, 0f))
            moveBy(Offset(width * 1.1f, 0f))
        }
        until("the pages to make room") { state.pages.map { it.id } == listOf(second, first, third) }
        capture("scan-drag")
        test.onNodeWithContentDescription("Page 2").performMouseInput { release() }
        test.waitForIdle()
        assertEquals(null, state.shown, "dragging must not open the page")
        press("More for page 3")
        tap("Move one place earlier")
        until("the page to move") { state.pages.map { it.id } == listOf(second, third, first) }
    }

    @Test
    fun goingBackAsksBeforePagesAreLost() = screen(camera = true) {
        add(tilted)
        press("Page 1")
        until("the page") { shows("Page 1 of 1") }
        goBack()
        until("all pages") { state.shown == null }
        goBack()
        until("the question") { shows("Throw this scan away?") }
        capture("scan-discard")
        tap("Keep scanning")
        assertTrue(state.open)
        press("Close the scan")
        tap("Throw away")
        until("the scan to close") { !state.open }
        assertFalse(state.pages.isNotEmpty())
    }

    @Test
    fun itLooksRightInTheDarkAndOnADesktop() {
        screen(dark = true, camera = true) {
            add(tilted, receipt)
            capture("scan-pages-dark")
            press("Page 1")
            capture("scan-page-dark")
        }
        screen(width = 1200f, height = 800f) {
            add(tilted, receipt, tilted)
            capture("scan-pages-desktop")
            press("Page 1")
            capture("scan-page-desktop")
        }
    }
}
