package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.nikhil914.pdfapp.data.FileTextStorage
import io.github.nikhil914.pdfapp.data.Library
import io.github.nikhil914.pdfapp.desktop.SingleInstance
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.nikhil914.pdfapp.reader.FitMode
import io.github.nikhil914.pdfapp.reader.ReaderAction
import io.github.nikhil914.pdfapp.reader.SidebarTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Frame
import java.awt.Toolkit
import java.awt.Window as AwtWindow
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File

fun main(args: Array<String>) {
    val files = args.map { File(it).absoluteFile }.filter(File::isFile).map(File::getPath)
    val instance = SingleInstance.claim(dataFolder(), files) ?: return
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val library = Library(FileTextStorage(dataFolder().resolve("library.json")))
    val store = AppStore(PdfiumEngine(), library, DesktopFileReader, scope, CACHE_BYTES, System::currentTimeMillis)

    // macOS hands over double-clicked files as events rather than arguments.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE)) {
        Desktop.getDesktop().setOpenFileHandler { event -> scope.launch { event.files.forEach { store.open(it.absolutePath) } } }
    }
    scope.launch { files.forEach(store::open) }
    val reopened = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    instance.listen { more ->
        scope.launch {
            more.forEach(store::open)
            reopened.emit(Unit)
        }
    }

    application {
        val appIcon = remember { BitmapPainter(readIcon()) }
        val state by store.state.collectAsState()
        Window(
            onCloseRequest = {
                scope.launch {
                    store.shutDown()
                    exitApplication()
                }
            },
            title = state.active?.let { "${it.name} - PDF App" } ?: "PDF App",
            icon = appIcon,
            state = rememberWindowState(width = 1200.dp, height = 860.dp),
        ) {
            LaunchedEffect(Unit) { reopened.collect { window.bringForward() } }
            val printing = remember { PrintController(scope, store::fail) }
            val pick = { pickPdfs(window).forEach { store.open(it.absolutePath) } }
            AppMenu(store, state, pick) { tab -> printing.print(tab.session.document, tab.name, window) }
            App(store, library, pick, ::browse, ::copy, Modifier.acceptPdfs { store.open(it.absolutePath) })
            PrintProgress(printing)
        }
    }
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
private fun FrameWindowScope.AppMenu(
    store: AppStore,
    state: AppState,
    onPick: () -> Unit,
    onPrint: (DocumentTab) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tab = state.active
    val session = tab?.session
    val open = tab != null
    MenuBar {
        Menu("File", mnemonic = 'F') {
            Item("Open…", shortcut = shortcut(Key.O), onClick = onPick)
            Item("Print…", enabled = open, shortcut = shortcut(Key.P)) { tab?.let(onPrint) }
            Item("Close tab", enabled = open, shortcut = shortcut(Key.W)) { tab?.let(store::close) }
        }
        Menu("Edit", mnemonic = 'E') {
            Item("Copy", enabled = open, shortcut = shortcut(Key.C)) {
                scope.launch { session?.let { copy(it.store.selectedText()) } }
            }
            Item("Find…", enabled = open, shortcut = shortcut(Key.F)) {
                session?.store?.dispatch(ReaderAction.ShowSidebar(SidebarTab.Search))
            }
        }
        Menu("View", mnemonic = 'V') {
            Item("Zoom in", enabled = open, shortcut = shortcut(Key.Equals)) { session?.viewport?.zoomIn() }
            Item("Zoom out", enabled = open, shortcut = shortcut(Key.Minus)) { session?.viewport?.zoomOut() }
            Item("Actual size", enabled = open, shortcut = shortcut(Key.One)) { session?.viewport?.zoomTo(1f) }
            Item("Fit width", enabled = open, shortcut = shortcut(Key.Two)) { session?.viewport?.fitTo(FitMode.Width) }
            Item("Fit page", enabled = open, shortcut = shortcut(Key.Zero)) { session?.viewport?.fitTo(FitMode.Page) }
        }
    }
}

private fun shortcut(key: Key) = KeyShortcut(key, ctrl = !isMac, meta = isMac)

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
