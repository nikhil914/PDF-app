package io.github.nikhil914.pdfapp.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.ai.AiChoice
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.AiHttp
import io.github.nikhil914.pdfapp.ai.AiService
import io.github.nikhil914.pdfapp.ai.SecretStore
import io.github.nikhil914.pdfapp.annotator.Annotator
import io.github.nikhil914.pdfapp.annotator.CommentFormat
import io.github.nikhil914.pdfapp.assist.AnswerPart
import io.github.nikhil914.pdfapp.assist.RecognitionState
import io.github.nikhil914.pdfapp.data.Appearance
import io.github.nikhil914.pdfapp.data.HomeSettings
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.data.ThemeChoice
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.desktop.OnnxNativeRuntime
import io.github.nikhil914.pdfapp.domain.AnnotationShape
import io.github.nikhil914.pdfapp.domain.BoxKind
import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.NewPage
import io.github.nikhil914.pdfapp.domain.PageMap
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignatureVerdict
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.bounds
import io.github.nikhil914.pdfapp.editing.DraftStorage
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.tools.StampChoice
import io.github.nikhil914.pdfapp.editing.tools.Tool
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.kite.KiteAnnotator
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.kite.Pkcs12Reader
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.library.HomeTool
import io.github.nikhil914.pdfapp.ocr.bundledOcr
import io.github.nikhil914.pdfapp.reader.FitMode
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.SidebarTab
import io.github.nikhil914.pdfapp.security.SecurityDialog
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import io.github.nikhil914.pdfapp.security.SigningDetails
import io.github.nikhil914.pdfapp.security.ui.FileKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MemoryStorage(var text: String? = null) : TextStorage {
    override suspend fun read() = text

    override suspend fun write(text: String) {
        this.text = text
    }
}

internal class MemoryDrafts(val files: MutableMap<String, ByteArray> = HashMap()) : DraftStorage {
    override suspend fun names() = files.keys.toList()

    override suspend fun read(name: String) = files[name]

    override suspend fun write(name: String, bytes: ByteArray) {
        files[name] = bytes
    }

    override suspend fun delete(name: String) {
        files.remove(name)
    }
}

internal class MemorySecrets : SecretStore {
    private val kept = HashMap<String, String>()

    override suspend fun read(name: String) = kept[name]

    override suspend fun write(name: String, secret: String) {
        kept[name] = secret
    }

    override suspend fun delete(name: String) {
        kept -= name
    }
}

/** Gives [answer] to every question. */
internal class FakeModel : AiHttp {
    var answer = ""
    val questions = ArrayList<String>()

    override suspend fun get(url: String, headers: Map<String, String>) = "{}"

    override fun post(url: String, headers: Map<String, String>, body: String) = flow {
        questions += body
        val text = answer.replace("\n", "\\n")
        for (event in listOf(
            """{"type":"content_block_delta","delta":{"type":"text_delta","text":"$text"}}""",
            """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""",
            """{"type":"message_stop"}""",
        )) {
            emit("data: $event")
            emit("")
        }
    }
}

internal class FakeFiles(private val files: MutableMap<String, ByteArray>, private val saveTargets: ArrayDeque<String>) : Files {
    var chosen = emptyList<String>()
    var chosenPictures = emptyList<String>()

    /** What files are dated. Android may change it without new content, or keep it when another app writes. */
    var time = 0

    override suspend fun read(location: String) =
        PdfFile(location, files[location] ?: throw FileAccessException("$location is no longer there."))

    override suspend fun write(location: String, bytes: ByteArray) {
        if (location == "Locked.pdf") throw FileAccessException("Locked.pdf is read-only.")
        files[location] = bytes
    }

    override suspend fun version(location: String) = if (location in files) time.toString() else null

    override suspend fun name(location: String) = location

    override suspend fun pickDocuments() = chosen

    override suspend fun pickOther(endings: List<String>) = files.keys.find { it.substringAfterLast('.') in endings }

    override suspend fun pickPictures() = chosenPictures

    override suspend fun pickSave(name: String) = saveTargets.removeFirstOrNull()

    override suspend fun pickFolder() = "folder"

    override suspend fun pick(kind: FileKind): ByteArray? = null

    var kept: Collection<String> = emptyList()

    override suspend fun keepOnly(locations: Collection<String>) {
        kept = locations
    }

    override suspend fun create(folder: String, name: String, bytes: ByteArray): String {
        val location = "$folder/" + freeName(name) { "$folder/$it" in files }
        files[location] = bytes
        return location
    }
}

/** Drives the real app and the real engine, drawing off screen. */
@OptIn(ExperimentalComposeUiApi::class)
class AppTest {
    private class Harness(scope: CoroutineScope, storage: TextStorage, val drafts: MemoryDrafts, width: Int, height: Int, density: Float, dark: Boolean) {
        val library = Library(storage)
        val files = HashMap<String, ByteArray>()
        val saveTargets = ArrayDeque<String>()
        val copied = ArrayList<String>()
        val opened = ArrayList<String>()
        val picker = FakeFiles(files, saveTargets)
        val pictures = MemoryDrafts()
        val back = BackStack()
        val scanned = ArrayList<DocumentTab>()
        val model = FakeModel()
        val ai = AiConnections(MemoryStorage(), MemorySecrets(), model, canRunHere = true)
        val store = AppStore(
            engine = PdfiumEngine(),
            library = library,
            annotator = KiteAnnotator(),
            security = SecurityTools(KiteSecurity(), Pkcs12Reader, SignatureBook(MemoryStorage())),
            ai = ai,
            editor = KitePageEditor(),
            files = picker,
            drafts = Drafts(drafts),
            toolbox = Toolbox(MemoryStorage(), "Ada", { NOON }, { "26 Dec 2026, 12:00" }),
            scope = scope,
            cacheBytes = CACHE,
            now = { 1L },
            today = { "26 Dec 2026" },
            previews = Previews(pictures),
            ocr = bundledOcr(OnnxNativeRuntime(threads = 2)),
            scanning = ScanTools(onScanned = scanned::add),
        )
        val scene = ImageComposeScene(width, height, Density(density), scope.coroutineContext) {
            App(store, library, onOpenUri = opened::add, onCopy = copied::add, dark = dark, back = back)
        }
        private var time = 0L

        val session get() = assertNotNull(store.state.value.active).session

        fun frame(): Image {
            time += 16_000_000
            return scene.render(time)
        }

        suspend fun until(what: String, seconds: Int = 20, condition: () -> Boolean) {
            try {
                withTimeout(seconds * 1000L) {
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

        /** Goes back once, as the system's back button does. */
        suspend fun goBack(closes: String, condition: () -> Boolean) {
            repeat(3) { frame().close() }
            assertTrue(back.goBack(), "nothing to go back from, but expected: $closes")
            until("back to close $closes", condition = condition)
        }

        fun close() = scene.close()
    }

    private fun run(
        storage: TextStorage = MemoryStorage(),
        width: Int = 1280,
        height: Int = 860,
        density: Float = 1f,
        drafts: MemoryDrafts = MemoryDrafts(),
        dark: Boolean = false,
        block: suspend Harness.() -> Unit,
    ): Unit = runBlocking(Dispatchers.Main) { // As in the app: Compose hands state changes over on this thread.
        val job = Job(coroutineContext[Job])
        val harness = Harness(CoroutineScope(coroutineContext + job), storage, drafts, width, height, density, dark)
        try {
            harness.block()
            harness.store.state.value.tabs.forEach { it.editor.markSaved() }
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

    /** Lets movement come to an end before a picture is taken. */
    private suspend fun Harness.rest() = repeat(60) {
        frame().close()
        delay(5)
    }

    /** Three files that were read before, the last of them locked. */
    private suspend fun Harness.readSomeFiles() {
        store.finishIntroduction()
        files["Field guide to northern lighthouses.pdf"] = testPdf(20)
        files["Harbour rules.pdf"] = javaClass.getResourceAsStream("/form.pdf")!!.use { it.readBytes() }
        files["Payslip.pdf"] = KiteSecurity().protect(DocumentFile(testPdf(2)), ProtectionSettings("open", "owner"))
        store.open("Payslip.pdf")
        until("the password question") { store.state.value.password != null }
        store.submitPassword("open")
        until("the document") { store.state.value.active != null }
        open("Harbour rules.pdf")
        open("Field guide to northern lighthouses.pdf")
        session.viewport.goTo(7)
        until("page 8") { session.store.state.value.currentPage == 7 }
        until("the pictures") { pictures.files.size == 2 }
        for (tab in store.state.value.tabs) store.close(tab)
        until("the start page") { store.state.value.tabs.isEmpty() }
        store.setFavourite("Harbour rules.pdf", true)
        store.openSample()
        until("the sample") { store.state.value.active != null }
        until("the picture of the sample") { pictures.files.size == 3 }
        store.close(tab)
        until("the start page") { store.state.value.tabs.isEmpty() }
        open("Field guide to northern lighthouses.pdf")
        store.close(tab)
        until("the start page") { store.state.value.tabs.isEmpty() }
        until("the reading position") { library.find("Field guide to northern lighthouses.pdf")?.page == 7 }
    }

    @Test
    fun startPageOnEveryScreen() {
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            run(width = 1080, height = 2340, density = 2.625f, dark = dark) {
                until("the introduction") { store.state.value.ready }
                delay(300)
                capture("home-phone-first-$theme")
                store.finishIntroduction()
                capture("home-phone-empty-$theme")
                readSomeFiles()
                capture("home-phone-$theme")
            }
            run(width = 1600, height = 2000, density = 2f, dark = dark) {
                readSomeFiles()
                capture("home-tablet-$theme")
            }
            run(width = 1280, height = 860, dark = dark) {
                readSomeFiles()
                capture("home-desktop-$theme")
                store.setHome(HomeSettings(asList = true))
                rest()
                capture("home-desktop-list-$theme")
            }
        }
    }

    @Test
    fun settingsReachWhatIsOpenAndWhatIsOpenedNext() = run(width = 1080, height = 2340, density = 2.625f) {
        files["Survey.pdf"] = testPdf(6)
        files["Other.pdf"] = testPdf(2)
        open("Survey.pdf")
        val first = tab
        until("the picture of the file") { pictures.files.size == 1 }
        store.showSettings()
        assertNull(store.state.value.active)
        capture("settings-phone-light")
        store.setAppearance(Appearance(ThemeChoice.Dark, reduceMotion = true))
        store.setReadingMode(ReadingMode.Sepia)
        store.changeTools { it.copy(author = "Grace", penOnly = true) }
        until("the settings to be kept") { library.data.value.settings.readingMode == ReadingMode.Sepia }
        val dark = capture("settings-phone-dark")
        assertTrue(dark.count { r, g, b -> r + g + b < 150 } > dark.width * dark.height / 8, "the app did not turn dark")
        store.clearPreviews()
        until("the pictures to go") { pictures.files.isEmpty() }

        assertEquals("Grace", first.tools.state.value.settings.author)
        assertTrue(first.tools.state.value.settings.penOnly)
        assertEquals(ReadingMode.Light, first.session.store.state.value.readingMode)
        goBack("the settings") { !store.state.value.settings }
        open("Other.pdf")
        assertEquals(ReadingMode.Sepia, session.store.state.value.readingMode)
        assertEquals("Grace", tab.tools.state.value.settings.author)
    }

    @Test
    fun problemsComeWithTheStepThatHelps() = run {
        files["Survey.pdf"] = testPdf(3)
        open("Survey.pdf")
        store.close(tab)
        until("the start page") { store.state.value.tabs.isEmpty() }
        files.remove("Survey.pdf")
        store.open("Survey.pdf")
        until("the problem") { store.state.value.problem != null }
        capture("problem-gone")
        val gone = store.state.value.problem!!
        assertEquals("Remove from the list", gone.action)
        store.dismissError()
        gone.onAction()
        until("the file to leave the list") { library.data.value.recent.isEmpty() }

        files["Locked.pdf"] = testPdf(3)
        open("Locked.pdf")
        dropTwoPages(3)
        saveTargets += "Copy.pdf"
        store.save(tab)
        until("the problem") { store.state.value.problem != null }
        capture("problem-not-saved")
        val unsaved = store.state.value.problem!!
        assertEquals("Not saved", unsaved.title)
        store.dismissError()
        unsaved.onAction()
        until("the copy") { files["Copy.pdf"] != null && !tab.editor.state.value.isModified }
    }

    @Test
    fun damagedAndLockedFilesAreExplained() {
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            run(width = 1080, height = 2340, density = 2.625f, dark = dark) {
                files["Broken.pdf"] = "This is not a PDF.".encodeToByteArray()
                store.open("Broken.pdf")
                until("the problem") { store.state.value.problem != null }
                assertTrue(store.state.value.problem!!.damaged)
                capture("problem-damaged-$theme")
                store.dismissError()

                files["Payslip.pdf"] = KiteSecurity().protect(DocumentFile(testPdf(2)), ProtectionSettings("open", "owner"))
                store.open("Payslip.pdf")
                until("the password question") { store.state.value.password != null }
                capture("password-$theme")
                store.cancelPassword()
            }
        }
    }

    @Test
    fun protectingAsksForOnePasswordFirst() = run(width = 1080, height = 2340, density = 2.625f) {
        files["Survey.pdf"] = testPdf(3)
        open("Survey.pdf")
        until("the document to be editable") { tab.editor.state.value.canEdit }
        tab.security.show(SecurityDialog.Protection)
        capture("protect-phone")
    }

    @Test
    fun toolsStartWithAFile() = run {
        files["Survey.pdf"] = testPdf(6)
        files["Other.pdf"] = testPdf(2)
        store.start(HomeTool.Sign)
        settle()
        assertEquals(0, store.state.value.tabs.size, "nothing was chosen")

        picker.chosen = listOf("Survey.pdf")
        store.start(HomeTool.Sign)
        until("the signatures") { store.state.value.active?.security?.state?.value?.dialog == SecurityDialog.Signatures }
        tab.security.show(null)
        // It is open already this time.
        store.show(null)
        store.start(HomeTool.Protect)
        until("the passwords") { store.state.value.active?.security?.state?.value?.dialog == SecurityDialog.Protection }
        tab.security.show(null)
        store.start(HomeTool.Organize)
        until("the organizer") { store.organizers.of(store.state.value.active)?.shrink == false }
        store.organizers.leave(tab)
        until("the reader") { store.organizers.of(tab) == null }
        store.start(HomeTool.Shrink)
        until("the smaller file") { store.organizers.of(tab)?.shrink == true }
        capture("home-shrink")
        store.organizers.leave(tab)
        until("the reader") { store.organizers.of(tab) == null }

        // A password in between does not lose the tool.
        files["Locked.pdf"] = KiteSecurity().protect(DocumentFile(testPdf(2)), ProtectionSettings("open", "owner"))
        picker.chosen = listOf("Locked.pdf")
        store.start(HomeTool.Protect)
        until("the password question") { store.state.value.password != null }
        store.submitPassword("owner")
        until("the passwords") { store.state.value.active?.takeIf { it.name == "Locked.pdf" }?.security?.state?.value?.dialog == SecurityDialog.Protection }
        tab.security.show(null)

        picker.chosen = listOf("Survey.pdf", "Other.pdf")
        store.start(HomeTool.Combine)
        until("all pages") { store.organizers.of(null)?.store?.state?.value?.plan?.size == 8 }
        store.organizers.leave(null)
        until("the start page") { store.organizers.of(null) == null }
        picker.chosen = emptyList()
        store.start(HomeTool.Combine)
        settle()
        until("the start page") { store.organizers.of(null) == null }
    }

    @Test
    fun aPhotoOfPaperBecomesADocument() = run {
        val photo = BufferedImage(900, 1200, BufferedImage.TYPE_INT_RGB)
        with(photo.createGraphics()) {
            color = Color(0x5B4636)
            fillRect(0, 0, 900, 1200)
            color = Color.WHITE
            fillRect(100, 100, 700, 990)
            dispose()
        }
        files["Photo.jpg"] = ByteArrayOutputStream().also { ImageIO.write(photo, "jpg", it) }.toByteArray()
        store.start(HomeTool.Scan)
        settle()
        assertEquals(false, store.scans.state.value.open, "nothing was chosen")

        picker.chosenPictures = listOf("Photo.jpg")
        store.start(HomeTool.Scan)
        until("the page") { store.scans.state.value.run { pages.size == 1 && work == null } }
        capture("scan-start")
        // No name was given, so the scan is still there.
        store.scans.save()
        until("the document") { store.scans.state.value.work != null }
        until("the question for a name") { store.scans.state.value.work == null }
        assertTrue(store.scans.state.value.open)

        saveTargets += "Scan.pdf"
        store.scans.save()
        until("the document to open") { store.state.value.active?.name == "Scan.pdf" }
        assertEquals(1, session.store.state.value.pageCount)
        until("the scan to close") { !store.scans.state.value.open }
        assertEquals(listOf(tab), scanned.toList())
        goBack("the document") { store.state.value.active == null }
        capture("scan-done")
    }

    @Test
    fun picturesOfFilesComeAndGoWithThem() = run {
        files["Survey.pdf"] = testPdf(3)
        open("Survey.pdf")
        until("the picture") { pictures.files.size == 1 }
        assertNotNull(store.previews?.find("Survey.pdf"))

        // What a password protects must not be left lying around as a picture.
        until("the security tools") { tab.security.state.value.details != null && tab.editor.state.value.canEdit }
        tab.security.protect(ProtectionSettings("open", "owner"))
        until("the password") { tab.editor.state.value.file.password == "owner" }
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified && !tab.state.value.saving }
        until("the picture to go") { pictures.files.isEmpty() }
        assertEquals(true, library.find("Survey.pdf")?.locked)

        files["Other.pdf"] = testPdf(2)
        open("Other.pdf")
        until("the picture") { pictures.files.size == 1 }
        for (tab in store.state.value.tabs) store.close(tab)
        until("the start page") { store.state.value.tabs.isEmpty() }
        store.forget("Other.pdf")
        until("the file to go") { library.find("Other.pdf") == null }
        rest()
        capture("home-removed")
        store.undoRemoval()
        until("the file to come back") { library.find("Other.pdf") != null }
        assertEquals(1, pictures.files.size)
        store.forget("Other.pdf")
        until("the offer to undo") { store.state.value.removed != null }
        store.settleRemoval()
        until("the picture to go") { pictures.files.isEmpty() }
        until("the copy to go") { picker.kept == listOf("Survey.pdf") }
    }

    @Test
    fun theSampleBecomesAFileOnlyWhenSaved() = run {
        store.openSample()
        until("the sample") { store.state.value.active != null }
        until("the outline") { session.store.state.value.outline.size == 3 }
        capture("sample")
        assertEquals(3, session.store.state.value.pageCount)
        session.store.dispatch(ReaderAction.Search(SearchQuery("lighthouse")))
        until("the search to finish") { session.store.state.value.search.let { !it.running && it.hits.size == 2 } }
        session.store.dispatch(ReaderAction.ShowSidebar(null))
        until("the document to be editable") { tab.editor.state.value.canEdit }
        store.toolbox.toggle()
        session.viewport.fitTo(FitMode.Page)
        settle()
        tab.tools.choose(Tool.Rectangle)
        drag(80f to 700f, 120f to 720f, 170f to 740f)
        until("the rectangle") { annotations.size == 1 }
        saveTargets += "Mine.pdf"
        store.save(tab)
        until("the new file") { tab.name == "Mine.pdf" && !tab.editor.state.value.isModified }
        assertEquals(1, KiteAnnotator().read(DocumentFile(files.getValue("Mine.pdf"))).annotations.items.size)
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
        session.viewport.scrollBy(Offset(0f, 300f))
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
    fun whatWasOpenComesBackInTheSameOrder() = run {
        for (name in listOf("A.pdf", "B.pdf", "C.pdf")) files[name] = testPdf(2)
        store.reopen(listOf("A.pdf", "B.pdf", "C.pdf"), active = "A.pdf")
        until("three tabs") { store.state.value.tabs.size == 3 && store.state.value.active?.location == "A.pdf" }
        assertEquals(listOf("A.pdf", "B.pdf", "C.pdf"), store.state.value.tabs.map { it.location })
        store.reopen(listOf("B.pdf"), active = null)
        until("the start page") { store.state.value.active == null }
    }

    @Test
    fun organizesPagesThenSavesAndUndoes() = run {
        files["Survey.pdf"] = testPdf(6)
        open("Survey.pdf")
        val tab = assertNotNull(store.state.value.active)
        until("the editor") { tab.editor.state.value.canEdit }
        session.viewport.goTo(4)
        until("page 5") { session.store.state.value.currentPage == 4 }
        session.store.dispatch(ReaderAction.ToggleBookmark)

        store.organizers.open(tab)
        until("the organizer") { store.organizers.of(tab)?.store?.state?.value?.busy == null && store.organizers.of(tab) != null }
        val organizer = store.organizers.of(tab)!!.store
        organizer.toggle(organizer.state.value.plan.pages[0].id)
        organizer.delete()
        assertEquals(5, organizer.state.value.plan.size)
        store.undo(tab)
        assertEquals(6, organizer.state.value.plan.size)
        store.redo(tab)
        capture("app-organizer")

        // Saving writes the page changes first and leaves the organizer.
        val shown = session
        store.save(tab)
        until("saving") { session !== shown && !tab.editor.state.value.isModified && !tab.state.value.saving }
        assertNull(store.organizers.of(tab))
        assertEquals(5, session.store.state.value.pageCount)
        assertEquals(listOf(3), session.store.state.value.bookmarks)
        assertEquals(5, PdfiumEngine().open(files.getValue("Survey.pdf")).also { it.close() }.pageCount)

        store.undo(tab)
        until("the page to come back") { session.store.state.value.pageCount == 6 }
        assertTrue(tab.editor.state.value.isModified)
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
        until("the tab to close") { store.state.value.tabs.size == 1 }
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

    /** Removes the first two pages, as the page tools do. */
    private suspend fun Harness.dropTwoPages(pages: Int): ByteArray {
        val tab = assertNotNull(store.state.value.active)
        until("the document to be editable") { tab.editor.state.value.canEdit }
        val bytes = testPdf(pages - 2)
        val before = tab.session
        tab.editor.replace("Delete pages", PageMap.identity(pages).delete(setOf(0, 1))) { DocumentFile(bytes) }
        until("the new version") { tab.session !== before }
        return bytes
    }

    @Test
    fun aChangedFileKeepsPlaceZoomAndBookmarks() = run {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        val first = session
        first.viewport.goTo(7)
        first.viewport.zoomTo(2f)
        first.viewport.scrollBy(Offset(0f, 300f))
        until("page 8") { first.store.state.value.currentPage == 7 }
        first.store.dispatch(ReaderAction.ToggleBookmark)
        // An open search must not pull the changed document to one of its hits.
        first.store.dispatch(ReaderAction.Search(SearchQuery("lighthouse"), reveal = false))
        until("the search to finish") { !first.store.state.value.search.running }
        val offset = first.viewport.offset.y - first.viewport.layout.placement(7)!!.rect.top
        dropTwoPages(20)
        until("the new search to finish") { session.store.state.value.search.let { !it.running && it.hits.isNotEmpty() } }
        settle()
        assertEquals(18, session.store.state.value.pageCount)
        assertEquals(5, session.viewport.currentPage)
        assertEquals(listOf(5), session.store.state.value.bookmarks)
        assertEquals(2f, session.viewport.zoom)
        assertEquals(offset, session.viewport.offset.y - session.viewport.layout.placement(5)!!.rect.top, 1f)
        val changed = session
        store.undo(store.state.value.active!!)
        until("the undone version") { session !== changed }
        assertEquals(20, session.store.state.value.pageCount)
        assertEquals(listOf(7), session.store.state.value.bookmarks)
        assertEquals(7, session.viewport.currentPage)
    }

    @Test
    fun savesExactlyTheEditedBytes() = run {
        val original = testPdf(20)
        files["Survey.pdf"] = original
        open("Survey.pdf")
        val tab = store.state.value.active!!
        val edited = dropTwoPages(20)
        assertTrue(tab.editor.state.value.isModified)
        capture("unsaved")
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        assertContentEquals(edited, files["Survey.pdf"])

        // Another program writes the file, so the next save has to ask.
        store.undo(tab)
        until("the undone version") { session.store.state.value.pageCount == 20 }
        files["Survey.pdf"] = testPdf(3)
        store.save(tab)
        until("the question") { store.state.value.question?.kind == Question.Kind.ChangedOnDisk }
        saveTargets += "Copy.pdf"
        store.state.value.question!!.answer(Answer.SaveAs)
        until("the copy") { tab.name == "Copy.pdf" }
        assertEquals("Copy.pdf", session.store.state.value.title)
        assertContentEquals(original, files["Copy.pdf"])
        assertContentEquals(testPdf(3), files["Survey.pdf"])
    }

    @Test
    fun onlyOtherContentIsAChangeOnDisk() = run {
        val original = testPdf(20)
        files["Survey.pdf"] = original
        open("Survey.pdf")
        val tab = store.state.value.active!!
        dropTwoPages(20)
        saveTargets += "Copy.pdf"
        store.saveAs(tab)
        until("the copy") { tab.name == "Copy.pdf" && !tab.editor.state.value.isModified }
        assertEquals("Copy.pdf", tab.session.store.state.value.title)

        repeat(2) { round ->
            picker.time++
            val edited = dropTwoPages(18 - 2 * round)
            store.save(tab)
            until("saving or a question") { !tab.editor.state.value.isModified || store.state.value.question != null }
            assertNull(store.state.value.question)
            assertContentEquals(edited, files["Copy.pdf"])
        }
        assertContentEquals(original, files["Survey.pdf"])

        // New content counts though the time is the same, and stays unless it is given up on purpose.
        val other = testPdf(3)
        files["Copy.pdf"] = other
        val edited = dropTwoPages(14)
        repeat(2) {
            store.save(tab)
            until("the question") { store.state.value.question?.kind == Question.Kind.ChangedOnDisk }
            store.state.value.question!!.answer(Answer.Cancel)
            until("the question to go") { store.state.value.question == null }
            assertTrue(tab.editor.state.value.isModified)
            assertContentEquals(other, files["Copy.pdf"])
        }
        store.save(tab)
        until("the question") { store.state.value.question?.kind == Question.Kind.ChangedOnDisk }
        store.state.value.question!!.answer(Answer.Overwrite)
        until("saving") { !tab.editor.state.value.isModified }
        assertContentEquals(edited, files["Copy.pdf"])
    }

    @Test
    fun aDraftOfAnOlderFileAsksBeforeReplacingTheNewerOne() {
        val left = HashMap<String, ByteArray>()
        run {
            files["Survey.pdf"] = testPdf(20)
            open("Survey.pdf")
            dropTwoPages(20)
            store.keepDrafts()
            until("the draft") { drafts.files.size == 2 }
            left += drafts.files
        }
        run(drafts = MemoryDrafts(left)) {
            val newer = testPdf(3)
            files["Survey.pdf"] = newer
            store.recover()
            until("the question") { store.state.value.question?.kind == Question.Kind.FoundOldDraft }
            store.state.value.question!!.answer(Answer.Restore)
            until("the document") { store.state.value.active?.editor?.state?.value?.canEdit == true }
            assertTrue(tab.editor.state.value.isModified)
            store.save(tab)
            until("the question") { store.state.value.question?.kind == Question.Kind.ChangedOnDisk }
            assertContentEquals(newer, files["Survey.pdf"])
            store.state.value.question!!.answer(Answer.Cancel)
        }
    }

    @Test
    fun closingAsksAboutUnsavedChanges() = run {
        files["Locked.pdf"] = testPdf(20)
        open("Locked.pdf")
        val tab = store.state.value.active!!
        dropTwoPages(20)
        suspend fun closeAnd(answer: Answer) {
            store.close(tab)
            until("the question") { store.state.value.question != null }
            store.state.value.question!!.answer(answer)
        }
        closeAnd(Answer.Cancel)
        until("the question to go") { store.state.value.question == null }
        assertEquals(1, store.state.value.tabs.size)
        // The file cannot be written, so the tab must stay open.
        closeAnd(Answer.Save)
        until("the error") { store.state.value.error != null }
        assertEquals("Locked.pdf is read-only.", store.state.value.error)
        assertEquals(1, store.state.value.tabs.size)
        store.dismissError()
        closeAnd(Answer.Discard)
        until("the tab to close") { store.state.value.tabs.isEmpty() }
    }

    private val Harness.tab get() = assertNotNull(store.state.value.active)

    private val Harness.annotations get() = tab.editor.state.value.annotations.items

    private suspend fun Harness.openToAnnotate(name: String = "Survey.pdf") {
        open(name)
        until("the document to be editable") { tab.editor.state.value.canEdit }
        if (!store.toolbox.shown.value) store.toolbox.toggle()
        session.viewport.fitTo(FitMode.Page)
        settle()
    }

    /** Moves through points given in page points from the top left of the first page. */
    private suspend fun Harness.drag(vararg points: Pair<Float, Float>, type: PointerType = PointerType.Mouse) {
        fun send(kind: PointerEventType, point: Pair<Float, Float>, down: Boolean) = scene.sendPointerEvent(
            eventType = kind,
            position = onScreen(0, point.first, point.second),
            type = type,
            buttons = PointerButtons(isPrimaryPressed = down),
            button = if (kind == PointerEventType.Move) null else PointerButton.Primary,
        )
        frame().close()
        send(PointerEventType.Press, points.first(), true)
        for (point in points.drop(1)) {
            send(PointerEventType.Move, point, true)
            frame().close()
        }
        send(PointerEventType.Release, points.last(), false)
        frame().close()
    }

    private suspend fun Harness.annotateEverything() {
        val tools = tab.tools
        tools.choose(Tool.Highlight)
        drag(74f to 148f, 200f to 148f, 560f to 148f)
        until("the highlight") { annotations.size == 1 }
        tools.choose(Tool.Squiggly)
        drag(74f to 176f, 300f to 176f)
        until("the underline") { annotations.size == 2 }
        tools.choose(Tool.Pen)
        val wave = (0..60).map { 90f + it * 3 to 330f + 30 * sin(it / 6f) }
        drag(*wave.toTypedArray())
        for ((index, tool) in listOf(Tool.Rectangle, Tool.Ellipse, Tool.Cloud, Tool.Arrow).withIndex()) {
            tools.choose(tool)
            val left = 80f + index * 110
            drag(left to 400f, left + 40 to 430f, left + 90 to 460f)
        }
        tools.choose(Tool.Text)
        drag(80f to 500f, 260f to 530f)
        until("the text dialog") { tools.state.value.textRequest != null }
        capture("annotate-text-dialog")
        tools.submitText("Check the depth here.\nDôležité: žltý kôň, Ελλάδα")
        // The dialog takes the pointer until it has faded out.
        settle()
        assertEquals(8, annotations.size)
        tools.choose(Tool.Stamp)
        tools.change(tools.state.value.settings.copy(stamp = StampChoice.Presets.first { it.signed }))
        drag(420f to 560f, 420f to 560f)
        assertEquals(9, annotations.size)
        tools.choose(Tool.Note)
        drag(500f to 330f, 500f to 330f)
        until("the note dialog") { tools.state.value.textRequest != null }
        tools.submitText("Is this still true?")
        val note = annotations.last()
        tools.reply(note.id, "Yes, checked today.")
        tools.openComment(note.id)
        capture("annotate-note")
        tools.choose(null)
        settle()
        assertEquals(10, annotations.size)
    }

    @Test
    fun annotationsAreDrawnSavedAndReadAgain() = run {
        val original = testPdf(3)
        files["Survey.pdf"] = original
        openToAnnotate()
        val plain = capture("annotate-tools")
        annotateEverything()
        assertEquals("Ada", annotations.first().author)
        val yellow = { r: Int, g: Int, b: Int -> r > 220 && g > 190 && b < 130 }
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Annotations))
        val drawn = capture("annotate-unsaved")
        assertTrue(drawn.count(yellow) > plain.count(yellow) + 300, "the highlight is missing")
        session.store.dispatch(ReaderAction.SetReadingMode(ReadingMode.Dark))
        capture("annotate-dark")
        session.store.dispatch(ReaderAction.SetReadingMode(ReadingMode.Light))

        repeat(20) { if (tab.editor.state.value.canUndo) tab.editor.undo() }
        assertEquals(0, annotations.size)
        assertTrue(!tab.editor.state.value.isModified)
        while (tab.editor.state.value.canRedo) tab.editor.redo()
        assertEquals(10, annotations.size)

        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        val saved = files.getValue("Survey.pdf")
        assertContentEquals(original, saved.copyOf(original.size))
        val before = annotations
        store.close(tab)
        until("the tab to close") { store.state.value.tabs.isEmpty() }
        openToAnnotate()
        assertEquals(before.map { it.contents to it.replies.map { reply -> reply.text } }, annotations.map { it.contents to it.replies.map { reply -> reply.text } })
        val reopened = capture("annotate-reopened")
        assertTrue(reopened.count(yellow) > plain.count(yellow) + 300, "the saved highlight is missing")

        // Taking hold of the rectangle moves it, and the file's own copy must not show below it.
        val box = annotations.first { (it.shape as? AnnotationShape.Box)?.kind == BoxKind.Rectangle }
        drag(80f to 430f, 80f to 430f)
        assertEquals(box.id, tab.tools.state.value.selected)
        drag(80f to 430f, 80f to 500f, 80f to 630f)
        assertEquals(box.bounds.bottom - 200, tab.editor.state.value.annotations[box.id]!!.bounds.bottom, 1f)
        capture("annotate-moved")
    }

    @Test
    fun aHandBesideThePenDoesNotDraw() = run {
        files["Survey.pdf"] = testPdf(3)
        openToAnnotate()
        // Strokes that follow each other at once belong to one drawing.
        fun strokes() = annotations.sumOf { (it.shape as AnnotationShape.Ink).strokes.size }
        tab.tools.choose(Tool.Pen)
        drag(100f to 330f, 150f to 340f, 200f to 330f, type = PointerType.Touch)
        assertEquals(1, strokes())
        drag(100f to 360f, 150f to 370f, 200f to 360f, type = PointerType.Stylus)
        assertEquals(2, strokes())
        assertTrue(tab.tools.state.value.settings.penOnly)
        drag(100f to 390f, 150f to 400f, 200f to 390f, type = PointerType.Touch)
        assertEquals(2, strokes())
        drag(150f to 370f, 151f to 370f, type = PointerType.Eraser)
        // Rubbing through the middle of a stroke leaves two.
        assertEquals(3, strokes())
        assertEquals("Erase", tab.editor.state.value.undoLabel)
    }

    @Test
    fun unsavedAnnotationsSurviveACrash() {
        val bytes = testPdf(3)
        val drafts = MemoryDrafts()
        val left = HashMap<String, ByteArray>()
        run(drafts = drafts) {
            files["Survey.pdf"] = bytes
            openToAnnotate()
            annotateEverything()
            until("the draft") { drafts.files.isNotEmpty() }
            store.keepDrafts()
            delay(200)
            left += drafts.files
        }
        assertEquals(emptySet(), drafts.files.keys, "a closed document left a draft")
        run(drafts = MemoryDrafts(left)) {
            files["Survey.pdf"] = bytes
            store.recover()
            until("the question") { store.state.value.question?.kind == Question.Kind.FoundDraft }
            capture("draft-question")
            store.state.value.question!!.answer(Answer.Restore)
            until("the annotations") { store.state.value.active != null && annotations.size == 10 }
            assertTrue(tab.editor.state.value.isModified)
            capture("draft-restored")
            tab.editor.undo()
            assertEquals(0, annotations.size)
        }
    }

    @Test
    fun commentsTravelBetweenDocuments() = run {
        files["Survey.pdf"] = testPdf(3)
        files["Copy.pdf"] = testPdf(3)
        openToAnnotate()
        annotateEverything()
        val annotator = Annotator(tab.editor, tab.tools, session, { "today" }, {}, {})
        saveTargets += "notes.xfdf"
        store.exportText("notes.xfdf", annotator.export(CommentFormat.Xfdf))
        until("the export") { "notes.xfdf" in files }
        assertTrue("The survey crew left the harbour" in annotator.export(CommentFormat.Markdown))
        val before = annotations
        openToAnnotate("Copy.pdf")
        val target = Annotator(tab.editor, tab.tools, session, { "today" }, {}, {})
        store.importText(listOf("xfdf"), target::import)
        until("the answer") { store.state.value.error != null }
        assertEquals("Comments imported.", store.state.value.error)
        assertEquals(before.map { it.contents }, annotations.map { it.contents })
        store.dismissError()
    }

    @Test
    fun annotationToolsFitAPhone() = run(width = 1080, height = 2200, density = 2.6f) {
        files["Survey.pdf"] = testPdf(3)
        openToAnnotate()
        tab.tools.choose(Tool.Pen)
        drag(100f to 330f, 150f to 340f, 200f to 330f, type = PointerType.Touch)
        capture("phone-annotate")
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Annotations))
        capture("phone-comments")
    }

    @Test
    fun backClosesOneThingAtATime() = run {
        files["Survey.pdf"] = testPdf(3)
        frame().close()
        assertTrue(!back.enabled, "the start page leaves the app")
        openToAnnotate()
        val reader = session.store
        tab.tools.choose(Tool.Pen)
        reader.dispatch(ReaderAction.Search(SearchQuery("lighthouse")))
        reader.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))

        goBack("the search panel") { reader.state.value.sidebar == null }
        assertEquals(Tool.Pen, tab.tools.state.value.tool)
        goBack("the pen") { tab.tools.state.value.tool == null }
        assertTrue(store.toolbox.shown.value)
        goBack("the annotation tools") { !store.toolbox.shown.value }
        val open = tab
        goBack("the document") { store.state.value.active == null }
        assertEquals(listOf(open), store.state.value.tabs)
        until("the start page") { !back.enabled }
    }

    @Test
    fun backKeepsUnsavedChanges() = run {
        files["Survey.pdf"] = testPdf(3)
        openToAnnotate()
        tab.tools.choose(Tool.Pen)
        drag(100f to 330f, 150f to 340f, 200f to 330f)
        val open = tab
        until("the stroke") { annotations.size == 1 }
        goBack("the pen") { open.tools.state.value.tool == null }
        goBack("the annotation tools") { !store.toolbox.shown.value }
        goBack("the document") { store.state.value.active == null }
        assertTrue(open.editor.state.value.isModified)
        store.show(open)
        settle()
        assertEquals(1, annotations.size)
    }

    @Test
    fun backLeavesTheOrganizerStepByStep() = run {
        files["Survey.pdf"] = testPdf(3)
        open("Survey.pdf")
        until("the document to be editable") { tab.editor.state.value.canEdit }
        store.organizers.open(tab)
        until("the organizer") { store.organizers.of(tab).let { it != null && it.store.state.value.busy == null } }
        val organizer = store.organizers.of(tab)!!.store
        organizer.toggle(organizer.state.value.plan.pages[0].id)
        goBack("the selection") { organizer.state.value.selection.isEmpty() }
        organizer.insertBlank(PagePattern.Blank)
        organizer.clearSelection()

        // Asks before the new page is lost.
        repeat(3) { frame().close() }
        assertTrue(back.goBack())
        capture("back-organizer-question")
        assertNotNull(store.organizers.of(tab))
        assertEquals(4, organizer.state.value.plan.size)
        organizer.undo()
        goBack("the organizer") { store.organizers.of(tab) == null }
        assertNotNull(store.state.value.active)
    }

    @Test
    fun backFromCombiningStaysInTheApp() = run {
        frame().close()
        store.organizers.open(null)
        until("the organizer") { store.organizers.of(null) != null }
        goBack("the organizer") { store.organizers.of(null) == null }
        until("the start page") { !back.enabled }
    }

    @Test
    fun backAsksBeforeForgettingRedactionMarks() = run {
        files["Survey.pdf"] = testPdf(3)
        open("Survey.pdf")
        until("the document to be read") { tab.security.state.value.canChange }
        tab.security.startRedacting()
        goBack("redacting without marks") { !tab.security.state.value.redacting }
        tab.security.mark(listOf(RedactionArea(0, PdfRect(72f, 680f, 300f, 700f))))
        repeat(3) { frame().close() }
        assertTrue(back.goBack())
        capture("back-redaction-question")
        assertEquals(1, tab.security.state.value.areas.size)
        assertTrue(tab.security.state.value.redacting)
    }

    @Test
    fun exportsSeveralFilesWithoutOverwriting() = run {
        val part = testPdf(1)
        files["folder/Part.pdf"] = byteArrayOf(1)
        assertTrue(store.export(listOf(PdfFile("Part.pdf", part), PdfFile("Other.pdf", part))))
        assertEquals(setOf("folder/Part.pdf", "folder/Part (2).pdf", "folder/Other.pdf"), files.keys.toSet())
        assertContentEquals(byteArrayOf(1), files["folder/Part.pdf"])
    }

    private suspend fun Harness.openForm(): DocumentTab {
        files["Form.pdf"] = javaClass.getResourceAsStream("/form.pdf")!!.use { it.readBytes() }
        open("Form.pdf")
        val tab = store.state.value.active!!
        session.viewport.fitTo(FitMode.Page)
        until("the form") { tab.editor.state.value.canEdit && tab.security.state.value.form.fields.isNotEmpty() }
        // A tool finds its page only once the content of the page is there.
        until("the page") { session.store.state.value.content[0] != null }
        settle()
        return tab
    }

    private fun Harness.drag(points: List<Offset>) {
        scene.press(PointerEventType.Move, points.first(), down = false)
        scene.press(PointerEventType.Press, points.first(), down = true)
        for (point in points.drop(1)) {
            scene.press(PointerEventType.Move, point, down = true)
            frame().close()
        }
        scene.press(PointerEventType.Release, points.last(), down = false)
    }

    @Test
    fun fillsAForm() = run(height = 1300) {
        val tab = openForm()
        fun value(name: String) = tab.security.state.value.let { state -> state.valuesOf(state.form.fields.first { it.name == name }) }
        capture("form")
        drag(listOf(onScreen(0, 57f, 842f - 327f)))
        until("the box to be ticked") { value("agree").isNotEmpty() }
        drag(listOf(onScreen(0, 87f, 842f - 197f)))
        until("the button to be chosen") { value("size") == listOf("Large") }
        drag(listOf(onScreen(0, 150f, 842f - 420f)))
        val born = tab.security.state.value.form.fields.first { it.name == "born" }
        tab.security.setField(born, listOf("31/02/2000"))
        capture("form-problem")
        tab.security.setField(born, listOf("28/02/2000"))
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified && tab.security.state.value.draft.changes.isEmpty() }
        val stored = KiteSecurity().form(DocumentFile(files.getValue("Form.pdf"))).fields.associate { it.name to it.values }
        assertEquals(listOf("28/02/2000"), stored["born"])
        assertEquals(listOf("Large"), stored["size"])
        capture("form-saved")
    }

    @Test
    fun drawsAndPlacesASignature() = run(height = 1300) {
        val tab = openForm()
        tab.security.show(SecurityDialog.Signatures)
        capture("signature-dialog")
        val middle = Offset(scene.width() / 2, scene.height() * 0.42f)
        drag(listOf(middle, middle + Offset(40f, -30f), middle + Offset(60f, 20f), middle + Offset(100f, -20f)))
        capture("signature-drawn")
        tab.security.show(null)
        tab.security.startPlacing(
            SignatureArt.Ink(listOf(listOf(InkPoint(2f, 20f), InkPoint(40f, 2f), InkPoint(60f, 22f), InkPoint(118f, 8f))), 120f, 24f, 2f, 0x1A3E9C),
        )
        settle()
        drag(listOf(onScreen(0, 400f, 300f)))
        until("the spot") { tab.security.state.value.placing?.placement != null }
        val before = tab.security.state.value.placing!!.placement!!.rect
        drag(listOf(onScreen(0, 400f, 300f), onScreen(0, 380f, 320f), onScreen(0, 360f, 340f)))
        val moved = tab.security.state.value.placing!!.placement!!.rect
        assertTrue(moved.left < before.left && moved.top < before.top, "the signature did not move")
        capture("signature-placing")
        val shown = session
        tab.security.finishPlacing()
        until("the signature") { session !== shown }
        capture("signature-placed")
        assertEquals("Add signature", tab.editor.state.value.undoLabel)
    }

    /** A throwaway key and certificate, made with the keytool that comes with Java. */
    private fun signer(): ByteArray {
        val file = File.createTempFile("signer", ".p12").apply { delete() }
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "signer", "-keyalg", "RSA",
            "-dname", "CN=Test Signer", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "secret",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        return file.readBytes().also { file.delete() }
    }

    @Test
    fun signsAndShowsWhoSigned() = run {
        val tab = openForm()
        val identity = tab.security.openIdentity(signer(), "secret")
        tab.security.signInvisibly(SigningDetails(identity, "Approval", ""))
        until("the signature") { tab.security.state.value.verdict == SignatureVerdict.UnknownSigner }
        capture("signed")
        tab.security.show(SecurityDialog.SignatureDetails)
        capture("signed-details")
        tab.security.trust(identity.certificate)
        until("trust") { tab.security.state.value.verdict == SignatureVerdict.Trusted }
        tab.security.show(null)
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        assertContentEquals(tab.editor.state.value.file.bytes, files["Form.pdf"])
        capture("signed-trusted")
    }

    @Test
    fun redactsWhatIsMarked() = run(height = 1300) {
        val tab = openForm()
        session.store.dispatch(ReaderAction.Search(SearchQuery("Jane Doe")))
        until("the search to finish") { !session.store.state.value.search.running }
        tab.security.startRedacting()
        settle()
        // Over the picture.
        drag(listOf(onScreen(0, 295f, 842f - 525f), onScreen(0, 340f, 842f - 510f), onScreen(0, 385f, 842f - 495f)))
        until("the mark") { tab.security.state.value.areas.size == 1 }
        tab.security.mark(session.store.state.value.search.hits.flatMap { hit -> hit.rects.map { RedactionArea(hit.page, it, line = true) } })
        capture("redaction-marked")
        tab.security.show(SecurityDialog.Redact)
        capture("redaction-question")
        val shown = session
        tab.security.redact()
        until("the redacted version") { session !== shown && tab.security.state.value.dialog == SecurityDialog.Leftovers }
        capture("redaction-leftovers")
        tab.security.show(null)
        assertTrue("Jane" !in session.store.state.value.content.getValue(0).text.text)
        assertTrue(!tab.editor.state.value.canUndo)
        capture("redacted")
    }

    /** Two pages that hold only the picture of a page, which is tilted a little. */
    private suspend fun scan(): ByteArray {
        val picture = SourceId(1)
        val pages = List(2) { NewPage(PageOrigin.Picture(picture), PdfPageSize(432f, 252f)) }
        val file = DocumentFile(File("../core/ocr/src/jvmTest/resources/scan.jpg").readBytes())
        return KitePageEditor().arrange(null, PagePlan.Empty.insert(0, pages), mapOf(picture to file))
    }

    private fun Harness.search(words: String) = session.store.dispatch(ReaderAction.Search(SearchQuery(words)))

    @Test
    fun scansBecomeSearchableAndCanBeRedacted() = run {
        files["Scan.pdf"] = scan()
        open("Scan.pdf")
        val tab = store.state.value.active!!
        val recognition = assertNotNull(tab.recognition)
        until("the document to be read") { tab.editor.state.value.canEdit }
        search("harbour")
        until("the search to finish") { !session.store.state.value.search.running }
        assertEquals(0, session.store.state.value.search.hits.size)

        val scanned = session
        recognition.start()
        until("the first page to be read") { recognition.state.value is RecognitionState.Reading }
        capture("recognition-progress")
        until("the recognized text", seconds = 90) { recognition.state.value is RecognitionState.Finished }
        assertEquals(RecognitionState.Finished("Text recognized on 2 pages. You can search and copy it now."), recognition.state.value)
        until("the searchable version") { session !== scanned }
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))
        search("harbour")
        until("the search to finish") { session.store.state.value.search.let { it.hits.isNotEmpty() && !it.running } }
        val hits = session.store.state.value.search.hits
        assertEquals(listOf(0, 0, 1, 1), hits.map { it.page })
        capture("recognition-search")
        recognition.dismiss()

        val searchable = session
        tab.security.mark(hits.flatMap { hit -> hit.rects.map { RedactionArea(hit.page, it, line = true) } })
        tab.security.redact()
        until("the redacted version") { session !== searchable && session.store.state.value.content[0] != null }
        val left = session.store.state.value.content.getValue(0).text.text
        assertTrue("arbour" !in left && "lighthouse" !in left && "coast" in left, left)
        tab.security.show(null)
        capture("recognition-redacted")

        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        val saved = PdfiumEngine().open(files.getValue("Scan.pdf"), null)
        assertTrue("arbour" !in saved.text(1).text && "Survey 1957" in saved.text(1).text)
        saved.close()
    }

    @Test
    fun recognitionFitsAPhone() = run(width = 1080, height = 2200, density = 2.6f) {
        files["Scan.pdf"] = scan()
        open("Scan.pdf")
        val tab = store.state.value.active!!
        until("the document to be read") { tab.editor.state.value.canEdit }
        assertNotNull(tab.recognition).start()
        until("the first page to be read") { tab.recognition?.state?.value is RecognitionState.Reading }
        capture("phone-recognition")
        tab.recognition?.stop()
        until("the recognition to stop", seconds = 60) { tab.recognition?.state?.value is RecognitionState.Finished }
        capture("phone-recognition-stopped")
    }

    @Test
    fun securityDialogs() = run {
        val tab = openForm()
        for (dialog in listOf(SecurityDialog.Certificate, SecurityDialog.Protection, SecurityDialog.Properties, SecurityDialog.FlattenForm)) {
            tab.security.show(dialog)
            capture("dialog-${dialog.name.lowercase()}")
        }
        tab.security.protect(ProtectionSettings("open", "owner"))
        until("the password") { tab.editor.state.value.file.password == "owner" && tab.security.state.value.details?.encrypted == true }
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        store.close(tab)
        until("the tab to close") { store.state.value.tabs.isEmpty() }
        store.open("Form.pdf")
        until("the password question") { store.state.value.password != null }
        store.submitPassword("open")
        until("the document") { store.state.value.active != null }
    }

    /** Annotations, a form, page changes and a password on one file, each through its own tool. */
    @Test
    fun allToolsShareOneDocument() = run(height = 1300) {
        val tab = openForm()
        val pages = session.store.state.value.pageCount
        fun annotations() = tab.editor.state.value.annotations.items
        store.toolbox.toggle()
        settle()
        tab.tools.choose(Tool.Rectangle)
        drag(listOf(onScreen(0, 400f, 60f), onScreen(0, 450f, 90f), onScreen(0, 500f, 110f)))
        until("the rectangle") { annotations().size == 1 }

        // While areas are marked for redaction, the page belongs to that tool alone.
        tab.security.startRedacting()
        settle()
        assertNull(tab.tools.state.value.tool)
        drag(listOf(onScreen(0, 295f, 842f - 525f), onScreen(0, 340f, 842f - 510f), onScreen(0, 385f, 842f - 495f)))
        until("the mark") { tab.security.state.value.areas.size == 1 }
        assertEquals(1, annotations().size)
        tab.security.stopRedacting()
        settle()

        // The value is still on its way when the organizer opens.
        val born = tab.security.state.value.form.fields.first { it.name == "born" }
        tab.security.setField(born, listOf("28/02/2000"))
        store.organizers.open(tab)
        until("the organizer") { store.organizers.of(tab).let { it != null && it.store.state.value.busy == null } }
        store.organizers.of(tab)!!.store.insertBlank(PagePattern.Lined)
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified && !tab.state.value.saving && store.organizers.of(tab) == null }
        until("the longer document") { session.store.state.value.pageCount == pages + 1 }

        until("the security tools") { tab.security.state.value.details != null && tab.editor.state.value.canEdit }
        tab.security.protect(ProtectionSettings("open", "owner"))
        until("the password") { tab.editor.state.value.file.password == "owner" }
        store.save(tab)
        until("saving") { !tab.editor.state.value.isModified }
        capture("all-tools")

        val saved = DocumentFile(files.getValue("Form.pdf"), "open")
        assertEquals(1, KiteAnnotator().read(saved).annotations.items.size)
        assertEquals(listOf("28/02/2000"), KiteSecurity().form(saved).fields.first { it.name == "born" }.values)
        assertEquals(pages + 1, PdfiumEngine().open(saved.bytes, saved.password).also { it.close() }.pageCount)
    }

    private suspend fun Harness.askAboutTheSurvey() {
        files["Survey.pdf"] = testPdf(20)
        open("Survey.pdf")
        val assistant = assertNotNull(store.state.value.active?.assistant)
        assistant.toggle()
        capture("assistant-start-${constraintsName()}")
        assistant.ask("What happened to the lighthouse?")
        assertTrue(assistant.state.value.settingUp, "nothing is set up yet")
        capture("assistant-setup-${constraintsName()}")
        assistant.setUp(false)
        ai.use(AiChoice(AiService.Claude, model = "claude-opus-5-6"), "sk-test")

        model.answer = "By noon it was **no longer in sight** [p. 2].\n\n- The wind had turned [p. 3].\n- Nobody spoke about the missing chart [p. 99]."
        assistant.ask("What happened to the lighthouse?")
        assertNotNull(assistant.state.value.consent)
        capture("assistant-consent-${constraintsName()}")
        assertTrue(model.questions.isEmpty(), "text was sent without consent")
        assistant.agree(always = false)
        until("the answer") { !assistant.state.value.running }
        assertNull(assistant.state.value.turns.single().problem)
        assertTrue("lighthouse was no longer in sight" in model.questions.single(), "the text of the pages is missing")
        capture("assistant-answer-${constraintsName()}")
    }

    private fun Harness.constraintsName() = if (scene.width() > scene.height()) "wide" else "phone"

    @Test
    fun answersQuestionsOnlyAfterConsent() = run {
        askAboutTheSurvey()
        val tab = assertNotNull(store.state.value.active)
        val assistant = assertNotNull(tab.assistant)
        fun sources() = assistant.state.value.turns.flatMap { it.answer }.filterIsInstance<AnswerPart.Source>().map { it.page }
        assertEquals(listOf(1, 2), sources())

        until("the editor") { tab.editor.state.value.canEdit }
        // Links follow their pages, and lose those that are gone.
        val before = tab.session
        tab.editor.replace("Delete a page", PageMap.identity(20).delete(setOf(1))) { file ->
            DocumentFile(testPdf(19), file.password)
        }
        until("the shorter document") { tab.session !== before }
        until("the links to follow") { sources() == listOf(1) }

        // What was removed for good must not live on in the conversation.
        tab.editor.replace("Redact", clearsHistory = true) { DocumentFile(testPdf(19), it.password) }
        until("the conversation to go") { assistant.state.value.turns.isEmpty() }
    }

    @Test
    fun backClosesTheAssistantBeforeWhatItCovers() = run(width = 1080, height = 2200, density = 2.6f) {
        files["Survey.pdf"] = testPdf(3)
        openToAnnotate()
        val assistant = assertNotNull(tab.assistant)
        assistant.toggle()
        session.store.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))
        goBack("the search panel") { session.store.state.value.sidebar == null }
        assertTrue(assistant.state.value.visible)
        goBack("the assistant") { !assistant.state.value.visible }
        assertTrue(store.toolbox.shown.value)
        assertNotNull(store.state.value.active)
    }

    @Test
    fun assistantFitsAPhone() = run(width = 1080, height = 2200, density = 2.6f) { askAboutTheSurvey() }

    @Test
    fun allToolsFitAPhone() = run(width = 1080, height = 2200, density = 2.6f) {
        val tab = openForm()
        store.toolbox.toggle()
        capture("phone-all-tools")
        tab.security.startRedacting()
        capture("phone-redacting")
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
        const val NOON = 1_798_286_400_000L
    }
}
