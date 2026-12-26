package io.github.nikhil914.pdfapp.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

object DesktopFileReader : FileReader {
    override suspend fun read(location: String): PdfFile = withContext(Dispatchers.IO) {
        val file = File(location)
        try {
            if (!file.isFile) throw FileReadException("${file.name} is no longer there.")
            if (file.length() > MAX_BYTES) throw FileReadException("${file.name} is larger than 2 GB, which this app cannot open.")
            PdfFile(file.name, file.readBytes())
        } catch (failure: IOException) {
            throw FileReadException("${file.name} could not be read.", failure)
        }
    }

    // The largest array the JVM can hold, less its header.
    private const val MAX_BYTES = Int.MAX_VALUE - 8L
}

internal fun pickPdfs(owner: Frame): List<File> {
    val dialog = FileDialog(owner, "Open PDF", FileDialog.LOAD)
    dialog.isMultipleMode = true
    // Windows ignores the filter and reads the pattern instead.
    dialog.setFilenameFilter { _, name -> name.endsWith(".pdf", ignoreCase = true) }
    if (isWindows) dialog.file = "*.pdf"
    dialog.isVisible = true
    return dialog.files.toList()
}

internal fun browse(uri: String) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else return
    try {
        val target = URI(uri)
        if (target.scheme == "mailto") {
            if (desktop.isSupported(Desktop.Action.MAIL)) desktop.mail(target)
        } else if (desktop.isSupported(Desktop.Action.BROWSE)) {
            desktop.browse(target)
        }
    } catch (_: URISyntaxException) {
        // A malformed link in the document has nowhere to go.
    } catch (_: IOException) {
        // No browser is set up.
    }
}

private val isWindows = System.getProperty("os.name").startsWith("Windows")
internal val isMac = System.getProperty("os.name").startsWith("Mac")

internal fun dataFolder(): File {
    val home = File(System.getProperty("user.home"))
    val base = when {
        isWindows -> System.getenv("APPDATA")?.let(::File) ?: home.resolve("AppData/Roaming")
        isMac -> home.resolve("Library/Application Support")
        else -> System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotEmpty() }?.let(::File) ?: home.resolve(".local/share")
    }
    return base.resolve("PDF App")
}
