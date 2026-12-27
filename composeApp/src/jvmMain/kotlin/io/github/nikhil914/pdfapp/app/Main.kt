package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.UrlConnectionHttp
import io.github.nikhil914.pdfapp.data.FileTextStorage
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.desktop.OnnxNativeRuntime
import io.github.nikhil914.pdfapp.desktop.SingleInstance
import io.github.nikhil914.pdfapp.desktop.desktopSecrets
import io.github.nikhil914.pdfapp.desktop.desktopSpeech
import io.github.nikhil914.pdfapp.editing.Drafts
import io.github.nikhil914.pdfapp.editing.FileDraftStorage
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
import io.github.nikhil914.pdfapp.security.SecurityTools
import io.github.nikhil914.pdfapp.security.SignatureBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.Window as AwtWindow
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.text.DateFormat
import java.util.Date

fun main(args: Array<String>) {
    val opened = args.map { File(it).absoluteFile }.filter(File::isFile).map(File::getPath)
    val instance = SingleInstance.claim(dataFolder(), opened) ?: return
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val library = Library(FileTextStorage(dataFolder().resolve("library.json")))
    val files = DesktopFiles()
    val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val engine = PdfiumEngine()
    val store = AppStore(
        engine = engine,
        annotator = KiteAnnotator(SystemFontOutliner),
        editor = KitePageEditor(),
        security = SecurityTools(KiteSecurity(), Pkcs12Reader, SignatureBook(FileTextStorage(dataFolder().resolve("signatures.json")))),
        ai = AiConnections(
            storage = FileTextStorage(dataFolder().resolve("ai.json")),
            secrets = desktopSecrets(dataFolder().resolve("keys")),
            http = UrlConnectionHttp(),
            canRunHere = true,
        ),
        library = library,
        files = files,
        drafts = Drafts(FileDraftStorage(dataFolder().resolve("drafts"))),
        toolbox = Toolbox(
            storage = FileTextStorage(dataFolder().resolve("tools.json")),
            author = System.getProperty("user.name").orEmpty(),
            now = System::currentTimeMillis,
            formatDate = { dates.format(Date(it)) },
        ),
        scope = scope,
        cacheBytes = CACHE_BYTES,
        now = System::currentTimeMillis,
        today = { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()) },
        previews = Previews(FileDraftStorage(dataFolder().resolve("previews"))),
        speech = SpeechTools(desktopSpeech(), FileTextStorage(dataFolder().resolve("speech.json"))),
        // One processor stays free for the window.
        ocr = bundledOcr(OnnxNativeRuntime((Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(1))),
        scanning = ScanTools(storage = FileDraftStorage(dataFolder().resolve("scan"))),
    )
    val printing = PrintController(engine, scope, store::fail)

    // macOS hands over double-clicked files as events rather than arguments.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE)) {
        Desktop.getDesktop().setOpenFileHandler { event -> scope.launch { event.files.forEach { store.open(it.absolutePath) } } }
    }
    store.recover()
    scope.launch { opened.forEach(store::open) }
    val reopened = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    instance.listen { more ->
        scope.launch {
            more.forEach(store::open)
            reopened.emit(Unit)
        }
    }

    application {
        val appIcon = remember { BitmapPainter(readIcon()) }
        val windowState = rememberWindowState(size = remember { startSize() }, position = WindowPosition(Alignment.Center))
        val state by store.state.collectAsState()
        Window(
            onCloseRequest = {
                scope.launch { if (store.shutDown()) exitApplication() }
            },
            title = state.active?.state?.collectAsState()?.let { "${it.value.name} - PDF App" } ?: "PDF App",
            icon = appIcon,
            state = windowState,
        ) {
            DisposableEffect(window) {
                files.owner = window
                onDispose { files.owner = null }
            }
            LaunchedEffect(Unit) { reopened.collect { window.bringForward() } }
            val print = { tab: DocumentTab -> printing.print(tab, window) }
            AppMenu(store, state, print)
            App(
                store,
                library,
                ::browse,
                ::copy,
                Modifier.acceptPdfs { store.open(it.absolutePath) },
                listOf(TabAction("Print…", AppIcons.Print, print)),
            )
            PrintProgress(printing)
        }
    }
}

/** Smaller screens would cut off the right and bottom of a fixed size. */
private fun startSize(): DpSize {
    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    return DpSize(minOf(1200, screen.width).dp, minOf(860, screen.height).dp)
}

private fun readIcon() =
    checkNotNull(AppStore::class.java.getResourceAsStream("/app-icon.png")).use { it.readAllBytes().decodeToImageBitmap() }

/** Windows only lets a background app flash its taskbar button, unless its window is on top. */
private fun AwtWindow.bringForward() {
    if (this is Frame) extendedState = extendedState and Frame.ICONIFIED.inv()
    isAlwaysOnTop = true
    toFront()
    requestFocus()
    isAlwaysOnTop = false
}

private fun copy(text: String) {
    if (text.isNotEmpty()) Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}

@Composable
private fun FrameWindowScope.AppMenu(store: AppStore, state: AppState, onPrint: (DocumentTab) -> Unit) {
    val scope = rememberCoroutineScope()
    val tab = state.active
    val session = tab?.state?.collectAsState()?.value?.sessionAt(again = state.pair?.inUse?.again == true)
    val editor = tab?.editor?.state?.collectAsState()?.value
    val open = tab != null
    val organizer = tab?.let { store.organizers.state.collectAsState().value[it] }
    val pages = organizer?.store?.state?.collectAsState()?.value?.history
    MenuBar {
        Menu("File", mnemonic = 'F') {
            Item("Open…", shortcut = shortcut(Key.O), onClick = store::pick)
            Item("Scan to PDF…") { store.start(HomeTool.Scan) }
            Item("Combine files…") { store.start(HomeTool.Combine) }
            Item("Save", enabled = editor?.isModified == true || organizer != null, shortcut = shortcut(Key.S)) { tab?.let(store::save) }
            Item("Save as…", enabled = open, shortcut = shortcut(Key.S, shift = true)) { tab?.let(store::saveAs) }
            Item("Print…", enabled = open, shortcut = shortcut(Key.P)) { tab?.let(onPrint) }
            Item("Settings…", shortcut = shortcut(Key.Comma), onClick = store::showSettings)
            Item("Close tab", enabled = open, shortcut = shortcut(Key.W)) { tab?.let(store::close) }
        }
        Menu("Edit", mnemonic = 'E') {
            Item((if (pages != null) pages.undoLabel else editor?.undoLabel)?.let { "Undo: $it" } ?: "Undo", enabled = (pages?.canUndo ?: editor?.canUndo) == true, shortcut = shortcut(Key.Z)) {
                tab?.let(store::undo)
            }
            Item(
                (if (pages != null) pages.redoLabel else editor?.redoLabel)?.let { "Redo: $it" } ?: "Redo",
                enabled = (pages?.canRedo ?: editor?.canRedo) == true,
                shortcut = shortcut(Key.Z, shift = true),
            ) { tab?.let(store::redo) }
            Item("Organize pages…", enabled = editor?.canEdit == true) { store.organizers.open(tab) }
            Item("Copy", enabled = open, shortcut = shortcut(Key.C)) {
                scope.launch { session?.let { copy(it.store.selectedText()) } }
            }
            Item("Find…", enabled = open, shortcut = shortcut(Key.F)) {
                session?.store?.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))
            }
            Item("Recognize text in scans", enabled = editor?.canEdit == true && organizer == null) { tab?.recognition?.start() }
            Item("Ask AI…", enabled = open && organizer == null) { tab?.assistant?.toggle() }
        }
        Menu("View", mnemonic = 'V') {
            store.narrator?.let { narrator ->
                val isRead = tab != null && narrator.isReading(tab)
                Item(if (isRead) "Stop reading aloud" else "Read aloud", enabled = open && organizer == null, shortcut = shortcut(Key.U, shift = true)) {
                    if (tab != null && session != null) narrator.toggle(tab, session)
                }
            }
            Item("Zoom in", enabled = open, shortcut = shortcut(Key.Equals)) { session?.viewport?.zoomIn() }
            Item("Zoom out", enabled = open, shortcut = shortcut(Key.Minus)) { session?.viewport?.zoomOut() }
            Item("Actual size", enabled = open, shortcut = shortcut(Key.One)) { session?.viewport?.zoomTo(1f) }
            Item("Fit width", enabled = open, shortcut = shortcut(Key.Two)) { session?.viewport?.fitTo(FitMode.Width) }
            Item("Fit page", enabled = open, shortcut = shortcut(Key.Zero)) { session?.viewport?.fitTo(FitMode.Page) }
            Separator()
            val pair = state.pair
            if (tab != null && pair == null) {
                Menu("Side by side", enabled = organizer == null) {
                    for (other in state.tabs) if (other !== tab) Item(other.name) { store.sideBySide.open(other) }
                    Item("This document, another place") { store.sideBySide.open(tab) }
                    Item("Open a file…") { store.sideBySide.openFile() }
                }
            }
            if (pair != null) {
                CheckboxItem("Scroll both together", pair.linked, onCheckedChange = store.sideBySide::link)
                Item("Swap sides", onClick = store.sideBySide::swap)
                Item("Leave side by side view") { store.sideBySide.close() }
            }
        }
    }
}

private fun shortcut(key: Key, shift: Boolean = false) = KeyShortcut(key, ctrl = !isMac, meta = isMac, shift = shift)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.acceptPdfs(onFile: (File) -> Unit): Modifier {
    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>
                val pdfs = files.filterIsInstance<File>().filter { it.extension.equals("pdf", ignoreCase = true) }
                pdfs.forEach(onFile)
                return pdfs.isNotEmpty()
            }
        }
    }
    return dragAndDropTarget({ it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, target)
}

private const val CACHE_BYTES = 256L shl 20
