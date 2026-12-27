package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.file_choose
import io.github.nikhil914.pdfapp.app.resources.file_choose_certificate
import io.github.nikhil914.pdfapp.app.resources.file_choose_folder
import io.github.nikhil914.pdfapp.app.resources.file_choose_picture
import io.github.nikhil914.pdfapp.app.resources.file_choose_pictures
import io.github.nikhil914.pdfapp.app.resources.file_gone
import io.github.nikhil914.pdfapp.app.resources.file_not_saved_named
import io.github.nikhil914.pdfapp.app.resources.file_open
import io.github.nikhil914.pdfapp.app.resources.file_open_pdf
import io.github.nikhil914.pdfapp.app.resources.file_read_only_named
import io.github.nikhil914.pdfapp.app.resources.file_replace
import io.github.nikhil914.pdfapp.app.resources.file_save_kind
import io.github.nikhil914.pdfapp.app.resources.file_too_large
import io.github.nikhil914.pdfapp.app.resources.file_unreadable_named
import io.github.nikhil914.pdfapp.security.ui.FileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import java.nio.file.Files as NioFiles

class DesktopFiles : Files {
    /** The window that file dialogs belong to. */
    var owner: Frame? = null

    override suspend fun read(location: String): PdfFile = withContext(Dispatchers.IO) {
        val file = File(location)
        try {
            if (!file.isFile) throw FileAccessException(getString(Res.string.file_gone, file.name))
            if (file.length() > MAX_BYTES) throw FileAccessException(getString(Res.string.file_too_large, file.name))
            PdfFile(file.name, file.readBytes())
        } catch (failure: IOException) {
            throw FileAccessException(getString(Res.string.file_unreadable_named, file.name), failure)
        }
    }

    /** Written beside the target first, so a full disk or a crash leaves the old file whole. */
    override suspend fun write(location: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val target = File(location).let { if (it.exists()) it.toPath().toRealPath().toFile() else it.absoluteFile }
        val temporary = target.resolveSibling(".${target.name}.${System.nanoTime()}.tmp")
        try {
            if (target.exists() && !target.canWrite()) {
                throw FileAccessException(getString(Res.string.file_read_only_named, target.name))
            }
            FileOutputStream(temporary).use {
                it.write(bytes)
                it.fd.sync()
            }
            keepPermissions(target, temporary)
            try {
                NioFiles.move(temporary.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                NioFiles.move(temporary.toPath(), target.toPath(), REPLACE_EXISTING)
            }
            Unit
        } catch (failure: IOException) {
            throw FileAccessException(getString(Res.string.file_not_saved_named, target.name), failure)
        } finally {
            temporary.delete()
        }
    }

    private fun keepPermissions(from: File, to: File) {
        if (!from.exists()) return
        try {
            NioFiles.setPosixFilePermissions(to.toPath(), NioFiles.getPosixFilePermissions(from.toPath()))
        } catch (_: UnsupportedOperationException) {
            // Windows takes them from the folder.
        }
    }

    override suspend fun version(location: String): String? = withContext(Dispatchers.IO) {
        File(location).takeIf(File::isFile)?.let { "${it.lastModified()}-${it.length()}" }
    }

    override suspend fun name(location: String): String = File(location).name

    override suspend fun pickDocuments(): List<String> = pick(getString(Res.string.file_open_pdf), listOf("pdf"))

    override suspend fun pickPictures(): List<String> = pick(getString(Res.string.file_choose_pictures), listOf("jpg", "jpeg", "png"))

    private fun pick(title: String, endings: List<String>): List<String> {
        val dialog = FileDialog(owner, title, FileDialog.LOAD)
        dialog.isMultipleMode = true
        // Windows ignores the filter and reads the pattern instead.
        dialog.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in endings }
        if (isWindows) dialog.file = endings.joinToString(";") { "*.$it" }
        dialog.isVisible = true
        return dialog.files.map { it.absolutePath }
    }

    override suspend fun pick(kind: FileKind): ByteArray? {
        val (title, endings) = when (kind) {
            FileKind.Picture -> getString(Res.string.file_choose_picture) to listOf("png", "jpg", "jpeg", "webp", "bmp")
            FileKind.Certificate -> getString(Res.string.file_choose_certificate) to listOf("p12", "pfx")
        }
        val dialog = FileDialog(owner, title, FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in endings }
        if (isWindows) dialog.file = endings.joinToString(";") { "*.$it" }
        dialog.isVisible = true
        val file = dialog.files.firstOrNull() ?: return null
        return withContext(Dispatchers.IO) {
            try {
                file.readBytes()
            } catch (_: IOException) {
                // Reported by whoever asked, as a file of the wrong kind.
                ByteArray(0)
            }
        }
    }

    override suspend fun pickOther(endings: List<String>): String? {
        val dialog = FileDialog(owner, getString(Res.string.file_open), FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> File(name).extension.lowercase() in endings }
        if (isWindows) dialog.file = endings.joinToString(";") { "*.$it" }
        dialog.isVisible = true
        return dialog.files.firstOrNull()?.absolutePath
    }

    override suspend fun pickSave(name: String): String? {
        val ending = File(name).extension
        val title = getString(Res.string.file_save_kind, ending.uppercase())
        val dialog = FileDialog(owner, title, FileDialog.SAVE)
        dialog.file = name
        dialog.isVisible = true
        val chosen = dialog.files.firstOrNull() ?: return null
        if (chosen.extension.equals(ending, ignoreCase = true)) return chosen.absolutePath
        val file = File(chosen.path + ".$ending")
        // The dialog asked about replacing the name without the ending, not this one.
        if (file.exists()) {
            val choice = JOptionPane.showConfirmDialog(owner, getString(Res.string.file_replace, file.name), title, JOptionPane.YES_NO_OPTION)
            if (choice != JOptionPane.YES_OPTION) return null
        }
        return file.absolutePath
    }

    override suspend fun pickFolder(): String? {
        val chooser = JFileChooser().apply {
            dialogTitle = getString(Res.string.file_choose_folder)
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        }
        val chosen = chooser.showDialog(owner, getString(Res.string.file_choose)) == JFileChooser.APPROVE_OPTION
        return chooser.selectedFile?.takeIf { chosen }?.absolutePath
    }

    override suspend fun create(folder: String, name: String, bytes: ByteArray): String {
        val file = File(folder, freeName(name) { File(folder, it).exists() })
        write(file.path, bytes)
        return file.absolutePath
    }

    private companion object {
        // The largest array the JVM can hold, less its header.
        const val MAX_BYTES = Int.MAX_VALUE - 8L
    }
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
