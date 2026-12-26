package io.github.nikhil914.pdfapp.organizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Uses the real screen on the real engines, drawing off screen. */
@OptIn(ExperimentalTestApi::class)
class OrganizerScreenTest {
    private class Host(var file: DocumentFile) : OrganizerHost {
        val replaced = ArrayList<String>()
        val exported = ArrayList<OrganizerFile>()

        override suspend fun current() = file

        override suspend fun replace(label: String, pages: PageMap?, change: suspend (DocumentFile) -> ByteArray) {
            file = DocumentFile(change(file), file.password)
            replaced += label
        }

        override suspend fun pick(kind: FileKind) = emptyList<OrganizerFile>()

        override suspend fun export(files: List<OrganizerFile>) = exported.addAll(files)

        override fun today() = "26 Dec 2026"
    }

    private class Screen(val test: SkikoComposeUiTest, val store: OrganizerStore, val host: Host) {
        var closed = false
        val state get() = store.state.value

        fun until(what: String, condition: () -> Boolean) = test.waitUntil(what, 20_000, condition)

        fun idle() = until("the work to finish") { state.busy == null }

        fun tap(text: String) = test.onNodeWithText(text).performClick()

        fun press(label: String) = test.onNodeWithContentDescription(label).performClick()

        /** The button of the open pane, which can share its name with one in the bar below it. */
        fun confirm(text: String) = test.onAllNodes(hasText(text) and hasClickAction()).onLast().performClick()

        fun page(number: Int) = test.onNodeWithContentDescription("Page $number")

        fun order() = state.plan.pages.map { it.id.toInt() + 1 }

        fun awaitPreview() = until("the preview") {
            test.onAllNodes(hasContentDescription("with the change", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

        fun capture(name: String) {
            test.waitForIdle()
            val image = test.onAllNodes(isRoot()).onLast().captureToImage()
            val folder = File("build/screenshots").apply { mkdirs() }
            val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)
            folder.resolve("$name.png").writeBytes(assertNotNull(png).bytes)
        }
    }

    private fun screen(
        width: Float = 1280f,
        height: Float = 860f,
        density: Float = 1f,
        newFile: Boolean = false,
        block: Screen.() -> Unit,
    ) = runSkikoComposeUiTest(Size(width, height), Density(density)) {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/sample.pdf")).use { it.readBytes() }
        val engine = PdfiumEngine()
        val document: PdfDocumentHandle? = if (newFile) null else runBlocking { engine.open(bytes) }
        val thread = Executors.newSingleThreadExecutor()
        val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
        val host = Host(DocumentFile(bytes))
        val screen = Screen(this, OrganizerStore(document, "Sample", engine, KitePageEditor(), host, scope), host)
        setContent { PdfAppTheme(dark = false) { OrganizerScreen(screen.store, "Sample.pdf", { screen.closed = true }) } }
        try {
            screen.idle()
            screen.block()
        } finally {
            runBlocking {
                screen.store.close()
                document?.close()
            }
            scope.cancel()
            thread.shutdown()
        }
    }

    @Test
    fun mouseDragMovesThePagesUnderIt() = screen {
        page(1).performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(30f, 0f))
            moveBy(Offset(width * 2.6f, 0f))
        }
        capture("organizer-drag")
        test.onNodeWithContentDescription("Page 1").performMouseInput { release() }
        test.waitForIdle()
        assertEquals(listOf(2, 3, 1, 4), order())
        press("Undo: Move pages")
        test.waitForIdle()
        assertEquals(listOf(1, 2, 3, 4), order())
    }

    @Test
    fun aFingerHoldsAPageBeforeMovingIt() = screen(width = 1080f, height = 2000f, density = 2.6f) {
        page(1).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
            moveBy(Offset(width * 1.2f, 0f))
            up()
        }
        test.waitForIdle()
        assertEquals(listOf(2, 1, 3, 4), order())
        page(2).performClick()
        capture("organizer-phone")
        tap("More")
        capture("organizer-phone-more")
        tap("Rotate left")
        test.waitForIdle()
        assertEquals(3, state.plan.pages[1].quarterTurns)
        tap("Rotate right")
        test.waitForIdle()
        assertEquals(0, state.plan.pages[1].quarterTurns)
        tap("Rotate right")
        test.waitForIdle()
        assertEquals(1, state.plan.pages[1].quarterTurns)
    }

    @Test
    fun editsPagesAndAppliesThem() = screen {
        page(2).performClick()
        tap("Rotate right")
        page(4).performClick()
        test.waitForIdle()
        assertEquals(2, state.selection.size)
        capture("organizer-selection")
        tap("Crop")
        test.waitForIdle()
        capture("organizer-crop")
        confirm("Crop")
        test.waitForIdle()
        press("Clear the selection")
        tap("Insert")
        tap("Grid page")
        test.waitForIdle()
        assertEquals(5, state.plan.size)
        capture("organizer-inserted")
        tap("Done")
        until("the screen to close") { closed }
        assertEquals(listOf("Organize pages"), host.replaced)
    }

    @Test
    fun showsMarksBeforeAddingThem() = screen {
        for ((entry, name) in listOf("Watermark…" to "watermark", "Header, footer and page numbers…" to "header", "Text…" to "text")) {
            tap("Add to pages")
            tap(entry)
            awaitPreview()
            capture("organizer-$name")
            if (name != "text") tap("Cancel")
        }
        test.onNode(hasSetTextAction()).performTextReplacement("Checked by the harbour office")
        confirm("Add")
        until("the screen to close") { closed }
        assertEquals(listOf("Add text"), host.replaced)
        assertTrue(host.file.bytes.isNotEmpty())
    }

    @Test
    fun splitsAndCompresses() = screen {
        tap("Split")
        tap("Every few pages")
        capture("organizer-split")
        confirm("Split")
        idle()
        until("the files") { host.exported.size == 4 }
        tap("OK")
        tap("Make smaller")
        capture("organizer-compress")
        confirm("Make smaller")
        until("the result") { state.message != null }
        capture("organizer-result")
        tap("OK")
        until("the screen to close") { closed }
    }

    @Test
    fun startsANewFileFromNothing() = screen(newFile = true) {
        capture("organizer-empty")
        store.insertBlank(PagePattern.Lined)
        test.waitForIdle()
        tap("Save")
        until("the screen to close") { closed }
        assertEquals("Sample.pdf", host.exported.single().name)
    }
}
