package io.github.nikhil914.pdfapp.web

import io.github.nikhil914.pdfapp.app.FileAccessException
import io.github.nikhil914.pdfapp.app.Files
import io.github.nikhil914.pdfapp.app.PdfFile
import io.github.nikhil914.pdfapp.app.resources.Res
import io.github.nikhil914.pdfapp.app.resources.file_moved
import io.github.nikhil914.pdfapp.app.resources.file_not_in_browser
import io.github.nikhil914.pdfapp.app.resources.file_save_refused
import io.github.nikhil914.pdfapp.security.ui.FileKind
import kotlinx.coroutines.await
import org.jetbrains.compose.resources.getString
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.khronos.webgl.toInt8Array
import org.w3c.files.File
import kotlin.js.Promise

/**
 * Files the user chose. Chrome and Edge let the page write back to them; elsewhere saving downloads
 * a copy. A location lasts only as long as the page, apart from open documents, which are also kept
 * in the browser so that unsaved changes can be brought back.
 */
internal class BrowserFiles : Files {
    /** At least one of the three is there. */
    private class Source(val name: String, val file: File? = null, val handle: FileHandle? = null, val bytes: ByteArray? = null)

    private val sources = HashMap<String, Source>()
    private var kept = emptySet<String>()
    private var saved = 0

    /** Makes [file] known and returns its location. */
    fun add(file: File): String = add(file, null)

    private fun add(file: File, handle: FileHandle?): String {
        val location = listOf(file.name, file.size.toString(), modified(file)).joinToString(SEPARATOR)
        sources[location] = Source(file.name, file, handle)
        return location
    }

    /** Keeps copies of the open documents and drops those of closed ones. */
    suspend fun keepOnly(open: Set<String>) {
        val before = kept
        kept = open
        for (location in before - open) Table.documents.delete(location)
        for (location in open - before) if (location in sources) Table.documents.write(location, read(location).bytes)
    }

    /** Drops what earlier visits left behind, apart from [needed]. */
    suspend fun tidy(needed: Set<String>) {
        for (location in Table.documents.keys()) if (location !in needed && location !in kept) Table.documents.delete(location)
    }

    override suspend fun read(location: String): PdfFile {
        val source = sources[location]
        val bytes = try {
            source?.bytes ?: source?.handle?.let { it.getFile().await<File>().read() } ?: source?.file?.read() ?: Table.documents.read(location)
        } catch (failure: JsException) {
            throw FileAccessException(getString(Res.string.file_moved), failure)
        } catch (failure: IllegalStateException) {
            throw FileAccessException(failure.message.orEmpty(), failure)
        }
        return PdfFile(name(location), bytes ?: throw FileAccessException(getString(Res.string.file_not_in_browser)))
    }

    override suspend fun write(location: String, bytes: ByteArray) {
        val handle = sources[location]?.handle
        if (handle != null) {
            try {
                replace(handle, bytes.toInt8Array()).await<JsAny?>()
            } catch (failure: JsException) {
                throw FileAccessException(getString(Res.string.file_save_refused), failure)
            }
        } else {
            download(name(location), bytes)
            sources[location] = Source(name(location), bytes = bytes)
        }
        if (location in kept) Table.documents.write(location, bytes)
    }

    override suspend fun version(location: String): String? = try {
        sources[location]?.handle?.let { modified(it.getFile().await<File>()) }
    } catch (_: JsException) {
        null
    }

    override suspend fun name(location: String): String = sources[location]?.name ?: location.substringBefore(SEPARATOR)

    override suspend fun pickDocuments(): List<String> {
        if (!hasOpenDialog()) return choose("application/pdf,.pdf", many = true).map(::add)
        val handles = try {
            showOpenDialog().await<JsArray<FileHandle>>()
        } catch (failure: JsException) {
            return if (wasCancelled(failure)) emptyList() else choose("application/pdf,.pdf", many = true).map(::add)
        }
        return List(handles.length) { handles[it]!! }.map { add(it.getFile().await(), it) }
    }

    override suspend fun pickOther(endings: List<String>): String? =
        choose(endings.joinToString(",") { ".$it" }, many = false).firstOrNull()?.let(::add)

    override suspend fun pickPictures(): List<String> = choose("image/*", many = true).map(::add)

    override suspend fun pick(kind: FileKind): ByteArray? {
        val file = choose(if (kind == FileKind.Picture) "image/*" else ".p12,.pfx", many = false).firstOrNull() ?: return null
        return try {
            file.read()
        } catch (_: JsException) {
            // Reported by whoever asked, as a file of the wrong kind.
            ByteArray(0)
        }
    }

    override suspend fun pickSave(name: String): String? {
        val handle = if (!hasSaveDialog()) {
            null
        } else {
            try {
                showSaveDialog(name).await<FileHandle>()
            } catch (failure: JsException) {
                if (wasCancelled(failure)) return null
                // Too long after the click for some browsers. A download needs no permission.
                null
            }
        }
        if (handle != null) {
            for ((location, source) in sources) {
                if (source.handle != null && isSame(source.handle, handle).await<JsBoolean>().toBoolean()) return location
            }
        }
        val location = listOf(handle?.name ?: name, "saved", "${++saved}").joinToString(SEPARATOR)
        sources[location] = Source(handle?.name ?: name, handle = handle, bytes = if (handle == null) ByteArray(0) else null)
        return location
    }

    /** Several files are downloaded one after the other. */
    override suspend fun pickFolder(): String = "downloads"

    override suspend fun create(folder: String, name: String, bytes: ByteArray): String {
        download(name, bytes)
        return listOf(name, "saved", "${++saved}").joinToString(SEPARATOR)
    }

    private fun download(name: String, bytes: ByteArray) =
        startDownload(name, bytes.toInt8Array(), if (name.endsWith(".pdf", ignoreCase = true)) "application/pdf" else "text/plain")

    private suspend fun choose(accept: String, many: Boolean): List<File> {
        val files: JsArray<File> = showFileInput(accept, many).await()
        return List(files.length) { files[it]!! }
    }

    private companion object {
        /** Not allowed in file names on any system. */
        const val SEPARATOR = "/"
    }
}

private external interface FileHandle : JsAny {
    val name: String

    fun getFile(): Promise<File>
}

private suspend fun File.read(): ByteArray = Int8Array(contentOf(this).await<ArrayBuffer>()).toByteArray()

private fun contentOf(file: File): Promise<ArrayBuffer> = js("file.arrayBuffer()")

private fun modified(file: File): String = js("String(file.lastModified)")

private fun wasCancelled(failure: JsException): Boolean = failure.thrownValue?.let(::isAbort) == true

private fun isAbort(error: JsAny): Boolean = js("error.name === 'AbortError'")

private fun hasOpenDialog(): Boolean = js("typeof showOpenFilePicker === 'function'")

private fun hasSaveDialog(): Boolean = js("typeof showSaveFilePicker === 'function'")

private fun showOpenDialog(): Promise<JsArray<FileHandle>> =
    js("showOpenFilePicker({ multiple: true, types: [{ description: 'PDF', accept: { 'application/pdf': ['.pdf'] } }] })")

private fun showSaveDialog(name: String): Promise<FileHandle> = js("showSaveFilePicker({ suggestedName: name })")

private fun isSame(one: FileHandle, other: FileHandle): Promise<JsBoolean> = js("one.isSameEntry(other)")

/** The browser writes to a copy and puts it in place only when everything has arrived. */
private fun replace(handle: FileHandle, content: Int8Array): Promise<JsAny?> =
    js("handle.createWritable().then(stream => stream.write(content).then(() => stream.close())).then(() => null)")

private fun showFileInput(accept: String, many: Boolean): Promise<JsArray<File>> = js(
    """
    new Promise(resolve => {
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = accept;
        input.multiple = many;
        input.onchange = () => resolve(Array.from(input.files));
        input.oncancel = () => resolve([]);
        input.click();
    })
    """,
)

private fun startDownload(name: String, content: Int8Array, type: String) {
    js(
        """
        const link = document.createElement('a');
        link.href = URL.createObjectURL(new Blob([content], { type: type }));
        link.download = name;
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 60000);
        """,
    )
}
