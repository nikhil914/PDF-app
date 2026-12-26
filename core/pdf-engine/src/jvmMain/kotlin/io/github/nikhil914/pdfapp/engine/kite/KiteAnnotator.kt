package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.domain.AnnotationReply
import io.github.nikhil914.pdfapp.domain.AnnotationSet
import io.github.nikhil914.pdfapp.domain.PdfAnnotation
import io.github.nikhil914.pdfapp.domain.PdfDate
import io.github.nikhil914.pdfapp.domain.bounds
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.FileAnnotations
import io.github.nikhil914.pdfapp.engine.GlyphOutliner
import io.github.nikhil914.pdfapp.engine.PdfAnnotator
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.writer.PdfEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

/** Reads and writes annotations with KitePDF. */
@OptIn(KiteRawApi::class)
class KiteAnnotator(private val outliner: GlyphOutliner? = null) : PdfAnnotator {
    override suspend fun read(file: DocumentFile): FileAnnotations = guarded("The comments in this file could not be read.") {
        val document = open(file)
        val pages = readPages(document)
        FileAnnotations(
            AnnotationSet(pages.flatMap { page -> page.entries.map { it.annotation } }),
            pages.flatMap { page -> page.entries.map { it.annotation.id to it.positions } }.toMap(),
            refusal(document),
        )
    }

    override suspend fun write(file: DocumentFile, changes: AnnotationChanges): DocumentFile {
        if (changes.isEmpty) return file
        return guarded("The comments could not be written into this file.") {
            val document = open(file)
            refusal(document)?.let { throw PdfEditException(it) }
            val editor = document.edit(SecureRandom().asKotlinRandom())
            ChangeWriter(document, editor, readPages(document)).apply(changes)
            DocumentFile(editor.saveIncremental(), file.password)
        }
    }

    private suspend fun <T> guarded(message: String, block: () -> T): T = withContext(Dispatchers.Default) {
        try {
            block()
        } catch (failure: PdfEditException) {
            throw failure
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Damaged files make the parser fail in many ways.
            throw PdfEditException(message, failure)
        }
    }

    private fun open(file: DocumentFile): PdfDocument =
        if (file.password == null) PdfDocument.open(file.bytes) else PdfDocument.open(file.bytes, file.password, null)

    private fun refusal(document: PdfDocument): String? {
        if (!document.permissions.canModifyAnnotations) return "The author of this document does not allow comments."
        return try {
            document.edit(SecureRandom().asKotlinRandom())
            null
        } catch (_: IllegalArgumentException) {
            "This document uses an old kind of protection (RC4) that this app can read but not write."
        }
    }

    private fun readPages(document: PdfDocument): List<PageAnnotations> =
        document.pages.mapIndexedNotNull { index, page -> page.reference?.let { PageAnnotations.read(document, index, it) } }

    private inner class ChangeWriter(
        private val document: PdfDocument,
        private val editor: PdfEditor,
        private val pages: List<PageAnnotations>,
    ) {
        private val lists = HashMap<Int, MutableList<PdfObject?>>()
        private val entries = pages.flatMap { page -> page.entries.map { it.annotation.id to (page to it) } }.toMap()
        private val fonts = HashMap<Boolean, PdfReference>()

        fun apply(changes: AnnotationChanges) {
            for (id in changes.removed) {
                val (page, entry) = entries[id] ?: continue
                val list = list(page)
                entry.positions.forEach { list[it] = null }
            }
            for (annotation in changes.updated) {
                val (page, entry) = entries[annotation.id] ?: continue
                if (annotation.page == page.index) {
                    update(page, entry, annotation)
                } else {
                    val list = list(page)
                    entry.positions.forEach { list[it] = null }
                    add(annotation)
                }
            }
            changes.added.forEach(::add)
            for ((index, list) in lists) {
                val reference = pages.first { it.index == index }.reference
                val page = document.resolve(reference) as PdfDictionary
                editor.updateObject(reference, PdfDictionary(page + ("Annots" to PdfArray(list.filterNotNull()))))
            }
        }

        private fun list(page: PageAnnotations) = lists.getOrPut(page.index) { page.items.toMutableList() }

        private fun add(annotation: PdfAnnotation) {
            val page = pages.find { it.index == annotation.page } ?: throw PdfEditException("Page ${annotation.page + 1} is missing.")
            val written = common(annotation) + visible(annotation) + mapOf("Type" to PdfName("Annot"), "P" to page.reference)
            val reference = editor.addObject(PdfDictionary(written))
            val list = list(page)
            list += reference
            for (reply in annotation.replies) list += editor.addObject(reply(reply, annotation, reference, page.reference))
        }

        private fun update(page: PageAnnotations, entry: StoredAnnotation, annotation: PdfAnnotation) {
            val redrawn = !annotation.looksLike(entry.annotation)
            val base = if (redrawn) entry.dictionary - REDRAWN else entry.dictionary
            val written = PdfDictionary(base + common(annotation) + if (redrawn) visible(annotation) else emptyMap())
            val list = list(page)
            val place = entry.positions.first()
            val reference = list[place] as? PdfReference ?: editor.allocateReference().also { list[place] = it }
            editor.updateObject(reference, written)

            val kept = annotation.replies.associateBy { it.id }
            for ((id, stored) in entry.replies) {
                val wanted = kept[id]
                val before = entry.annotation.replies.first { it.id == id }
                if (wanted == null) {
                    list[stored.position] = null
                } else if (wanted != before) {
                    val target = list[stored.position] as? PdfReference
                        ?: editor.allocateReference().also { list[stored.position] = it }
                    editor.updateObject(target, PdfDictionary(stored.dictionary + reply(wanted, annotation, reference, page.reference)))
                }
            }
            for (reply in annotation.replies) {
                if (reply.id !in entry.replies) list += editor.addObject(reply(reply, annotation, reference, page.reference))
            }
        }

        private fun common(annotation: PdfAnnotation): Map<String, PdfObject> = buildMap {
            put("NM", text(annotation.id))
            put("Contents", text(annotation.contents))
            if (annotation.author.isNotEmpty()) put("T", text(annotation.author))
            if (annotation.createdAt != 0L) put("CreationDate", text(PdfDate.format(annotation.createdAt)))
            if (annotation.modifiedAt != 0L) put("M", text(PdfDate.format(annotation.modifiedAt)))
        }

        private fun visible(annotation: PdfAnnotation): Map<String, PdfObject> {
            val appearance = appearance(annotation, outliner) { bold ->
                fonts.getOrPut(bold) { editor.addObject(standardFont(bold)) }
            } ?: return emptyMap()
            return describe(annotation) + ("AP" to PdfDictionary(mapOf("N" to editor.addObject(appearance))))
        }

        private fun reply(reply: AnnotationReply, parent: PdfAnnotation, reference: PdfReference, page: PdfReference) = PdfDictionary(
            buildMap {
                put("Type", PdfName("Annot"))
                put("Subtype", PdfName("Text"))
                put("Rect", rectangle(parent.bounds))
                put("F", PdfInt(PRINT))
                put("P", page)
                put("NM", text(reply.id))
                put("IRT", reference)
                put("RT", PdfName("R"))
                put("T", text(reply.author))
                put("Contents", text(reply.text))
                if (reply.createdAt != 0L) {
                    put("CreationDate", text(PdfDate.format(reply.createdAt)))
                    put("M", text(PdfDate.format(reply.createdAt)))
                }
                // Replies belong in a list of comments; without an appearance viewers draw an icon for each.
                put("AP", PdfDictionary(mapOf("N" to editor.addObject(EMPTY_APPEARANCE))))
            },
        )
    }

    private companion object {
        /** Entries that describe the old look and would win over the new one in some viewers. */
        val REDRAWN = setOf("AP", "AS", "RC", "DS", "BS", "Border", "BE", "RD", "IC", "C", "CA", "ca", "BM", "CL", "LE", "IT", PRIVATE)
        val EMPTY_APPEARANCE = PdfStream(
            PdfDictionary(
                mapOf(
                    "Type" to PdfName("XObject"),
                    "Subtype" to PdfName("Form"),
                    "BBox" to PdfArray(listOf(PdfInt(0), PdfInt(0), PdfInt(1), PdfInt(1))),
                ),
            ),
            ByteArray(0),
        )
    }
}
