package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.security.ui.FilePicker

class PdfFile(val name: String, val bytes: ByteArray)

/** Files by path on desktop or content URI on Android, and the system's own file dialogs. */
interface Files : FilePicker {
    /** @throws FileAccessException with a message fit to show */
    suspend fun read(location: String): PdfFile

    /**
     * Replaces the whole file with exactly these bytes.
     *
     * @throws FileAccessException with a message fit to show
     */
    suspend fun write(location: String, bytes: ByteArray)

    /** Something that changes when another program changes the file; null when that cannot be told. */
    suspend fun version(location: String): String?

    suspend fun name(location: String): String

    /** Asks for PDFs to open; empty when cancelled. */
    suspend fun pickDocuments(): List<String>

    /** Asks for a file that is not a PDF, by its ending; null when cancelled. */
    suspend fun pickOther(endings: List<String>): String?

    /** Asks for pictures; empty when cancelled. */
    suspend fun pickPictures(): List<String>

    /** Asks where to save a file of the kind [name] ends in; null when cancelled. */
    suspend fun pickSave(name: String): String?

    /** Asks for a folder for several files; null when cancelled. */
    suspend fun pickFolder(): String?

    /** Writes a new file into a folder from [pickFolder], under another name if [name] is taken. Returns its location. */
    suspend fun create(folder: String, name: String, bytes: ByteArray): String

    /** Lets go of whatever was kept for reading files again, except for these. */
    suspend fun keepOnly(locations: Collection<String>) = Unit
}

class FileAccessException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** "Report.pdf" becomes "Report (2).pdf" when [taken] says the name is in use. */
fun freeName(name: String, taken: (String) -> Boolean): String {
    if (!taken(name)) return name
    val stem = name.substringBeforeLast('.', name)
    val extension = name.removePrefix(stem)
    return generateSequence(2) { it + 1 }.map { "$stem ($it)$extension" }.first { !taken(it) }
}
