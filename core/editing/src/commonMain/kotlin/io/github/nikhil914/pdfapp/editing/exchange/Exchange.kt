package io.github.nikhil914.pdfapp.editing.exchange

import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.editing.AnnotationChange
import io.github.nikhil914.pdfapp.editing.EditAnnotations
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class ExchangeException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Annotations read from a comment file. [skipped] counts those of kinds this app cannot place. */
class ImportedAnnotations(val items: List<PdfAnnotation>, val skipped: Int)

/** Reads a comment file, telling the two formats apart by content. */
fun readAnnotations(text: String): ImportedAnnotations {
    val start = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
    return when {
        start.startsWith("{") -> AnnotationJson.read(start)
        start.startsWith("<") -> Xfdf.read(start)
        else -> throw ExchangeException("This is not an XFDF or JSON comment file.")
    }
}

/**
 * One step that brings [imported] into [current]. A comment both sides know keeps the newer text and
 * every reply, so files can be passed around a group. Null when there is nothing new.
 */
fun importCommand(current: AnnotationSet, imported: List<PdfAnnotation>, pageCount: Int): EditAnnotations? {
    val changes = imported.filter { it.page in 0 until pageCount }.distinctBy { it.id }.mapNotNull { theirs ->
        val ours = current[theirs.id] ?: return@mapNotNull AnnotationChange(null, theirs)
        val newer = if (theirs.modifiedAt > ours.modifiedAt) theirs else ours
        val replies = (ours.replies + theirs.replies).distinctBy { it.id }.sortedBy { it.createdAt }
        val merged = newer.copy(replies = replies)
        if (merged == ours) null else AnnotationChange(ours, merged)
    }
    return if (changes.isEmpty()) null else EditAnnotations("Import comments", changes)
}

/** This app's own format. It keeps everything, pen pressure included. */
object AnnotationJson {
    @Serializable
    private data class Document(val format: String = "", val version: Int = 0, val annotations: List<PdfAnnotation> = emptyList())

    private const val FORMAT = "pdf-app-annotations"
    private const val VERSION = 1
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = true
    }

    fun write(items: List<PdfAnnotation>): String = json.encodeToString(Document(FORMAT, VERSION, items))

    fun read(text: String): ImportedAnnotations {
        val document = try {
            json.decodeFromString<Document>(text)
        } catch (failure: SerializationException) {
            throw ExchangeException("This comment file is damaged.", failure)
        }
        if (document.format != FORMAT) throw ExchangeException("This is not a comment file from this app.")
        if (document.version > VERSION) throw ExchangeException("This comment file needs a newer version of the app.")
        return ImportedAnnotations(document.annotations, 0)
    }
}
