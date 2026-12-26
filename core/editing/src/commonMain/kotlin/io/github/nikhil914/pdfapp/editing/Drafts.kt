package io.github.nikhil914.pdfapp.editing

import io.github.nikhil914.pdfapp.domain.AnnotationChanges
import io.github.nikhil914.pdfapp.engine.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Small files by name. [write] must leave either the old content or the new, even after a crash. */
interface DraftStorage {
    suspend fun names(): List<String>

    suspend fun read(name: String): ByteArray?

    suspend fun write(name: String, bytes: ByteArray)

    suspend fun delete(name: String)
}

@Serializable
private data class DraftRecord(
    val location: String,
    /** Identifies the file on disk the edits started from. */
    val origin: String,
    /** The edited file, when more than annotations changed. */
    val fileName: String? = null,
    val changes: AnnotationChanges = AnnotationChanges(),
)

class RestoredDraft(
    /** The edited file to open in place of the one on disk, or null when only annotations changed. */
    val bytes: ByteArray?,
    val changes: AnnotationChanges,
    /** The file on disk is no longer the one these edits were made to. */
    val originChanged: Boolean,
)

/** Unsaved work of open documents, kept on this device until it is saved or thrown away. */
class Drafts(private val storage: DraftStorage) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    /** The edited file already stored for a location, so that it is not written on every change. */
    private val storedFiles = HashMap<String, Pair<DocumentFile, String>>()

    suspend fun find(location: String, onDisk: ByteArray): RestoredDraft? = lock.withLock {
        val record = record(location) ?: return null
        val bytes = record.fileName?.let { storage.read(it) ?: return null }
        RestoredDraft(bytes, record.changes, record.origin != fingerprint(onDisk))
    }

    suspend fun discard(location: String) = lock.withLock { remove(location) }

    /**
     * Keeps the draft of one document up to date until cancelled.
     *
     * @param onDisk the file at [location] when it was opened
     * @param onFailure told when a draft could not be written; the next change tries again
     */
    suspend fun keep(location: String, onDisk: DocumentFile, editor: DocumentEditor, onFailure: (Exception) -> Unit) {
        val origin = fingerprint(onDisk.bytes)
        var cleared = editor.state.value.clearedHistory
        editor.state
            .map { Triple(it.file to it.annotations, it.isModified, it.ready) to it }
            .distinctUntilChanged { old, new -> old.first == new.first }
            .collectLatest { (_, state) ->
                if (!state.ready) return@collectLatest
                if (state.clearedHistory != cleared) {
                    // What was removed for good must not wait in an old draft.
                    discard(location)
                    cleared = state.clearedHistory
                }
                if (state.isModified) delay(PAUSE)
                try {
                    save(location, origin, onDisk, editor, state)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    onFailure(failure)
                }
            }
    }

    /** Writes the draft now, for when the app is about to stop. */
    suspend fun save(location: String, onDisk: DocumentFile, editor: DocumentEditor) =
        save(location, fingerprint(onDisk.bytes), onDisk, editor, editor.state.value)

    private suspend fun save(location: String, origin: String, onDisk: DocumentFile, editor: DocumentEditor, state: EditorState) {
        if (!state.ready) return
        if (!state.isModified) return discard(location)
        // A protected document must not leave its comments readable in a plain draft.
        val file = if (state.file.password != null && !state.changes.isEmpty) editor.current() else state.file
        val changes = if (file === state.file) state.changes else AnnotationChanges()
        lock.withLock {
            val previous = record(location)?.fileName
            val name = when {
                file.bytes === onDisk.bytes -> null
                storedFiles[location]?.first === file -> storedFiles.getValue(location).second
                else -> nextName(location, previous).also { storage.write(it, file.bytes) }
            }
            val record = DraftRecord(location, origin, name, changes)
            // The record is written last: until then the old one and its file stay valid.
            storage.write(recordName(location), json.encodeToString(record).encodeToByteArray())
            if (name == null) storedFiles.remove(location) else storedFiles[location] = file to name
            if (previous != null && previous != name) storage.delete(previous)
        }
    }

    private suspend fun record(location: String): DraftRecord? {
        val bytes = storage.read(recordName(location)) ?: return null
        val record = runCatching { json.decodeFromString<DraftRecord>(bytes.decodeToString()) }.getOrNull()
        return record?.takeIf { it.location == location }
    }

    private suspend fun remove(location: String) {
        storedFiles.remove(location)
        storage.delete(recordName(location))
        val prefix = key(location) + "-"
        storage.names().filter { it.startsWith(prefix) }.forEach { storage.delete(it) }
    }

    private fun nextName(location: String, previous: String?): String {
        val number = previous?.substringAfterLast('-')?.substringBefore('.')?.toIntOrNull() ?: 0
        return "${key(location)}-${number + 1}.pdf"
    }

    private fun recordName(location: String) = "${key(location)}.json"

    private fun key(location: String) = hash(location.encodeToByteArray())

    private suspend fun fingerprint(bytes: ByteArray) = withContext(Dispatchers.Default) { "${bytes.size}-${hash(bytes)}" }

    /** FNV-1a over 64 bits: tells files apart, but is no protection against forgery. */
    private fun hash(bytes: ByteArray): String {
        var value = -0x340d631b7bdddcdbL
        for (byte in bytes) value = (value xor (byte.toLong() and 255)) * 0x100000001b3L
        return value.toULong().toString(16).padStart(16, '0')
    }

    private companion object {
        const val PAUSE = 800L
    }
}
