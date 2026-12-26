package io.github.nikhil914.pdfapp.data

import io.github.nikhil914.pdfapp.domain.LayoutMode
import io.github.nikhil914.pdfapp.domain.ReadingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A file the user has opened. [location] is a path on desktop and a content URI on Android. */
@Serializable
data class RecentFile(
    val location: String,
    val name: String,
    val openedAt: Long,
    val page: Int = 0,
    val pageCount: Int = 0,
    val bookmarks: List<Int> = emptyList(),
)

@Serializable
data class ReaderSettings(
    val readingMode: ReadingMode = ReadingMode.Light,
    val layoutMode: LayoutMode = LayoutMode.Continuous,
    val coverAlone: Boolean = true,
    val rightToLeft: Boolean = false,
)

@Serializable
data class LibraryData(
    val recent: List<RecentFile> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
)

interface TextStorage {
    suspend fun read(): String?

    suspend fun write(text: String)
}

/** Recent files, reading positions, bookmarks and settings, kept on this device only. */
class Library(private val storage: TextStorage) {
    private val lock = Mutex()
    private val mutableData = MutableStateFlow(LibraryData())

    val data: StateFlow<LibraryData> = mutableData.asStateFlow()

    suspend fun load() = lock.withLock {
        val stored = storage.read() ?: return@withLock
        // An unreadable file means losing the history, not failing to start.
        mutableData.value = runCatching { json.decodeFromString<LibraryData>(stored) }.getOrDefault(LibraryData())
    }

    fun find(location: String): RecentFile? = data.value.recent.find { it.location == location }

    suspend fun opened(location: String, name: String, pageCount: Int, now: Long) = update { data ->
        val known = data.recent.find { it.location == location }
        val entry = known?.copy(name = name, openedAt = now, pageCount = pageCount)
            ?: RecentFile(location, name, now, pageCount = pageCount)
        data.copy(recent = (listOf(entry) + data.recent.filter { it.location != location }).take(MAX_RECENT))
    }

    suspend fun setPage(location: String, page: Int) = updateFile(location) { it.copy(page = page) }

    suspend fun setBookmarks(location: String, pages: List<Int>) =
        updateFile(location) { it.copy(bookmarks = pages.distinct().sorted()) }

    suspend fun forget(location: String) = update { data ->
        data.copy(recent = data.recent.filter { it.location != location })
    }

    suspend fun setSettings(settings: ReaderSettings) = update { it.copy(settings = settings) }

    private suspend fun updateFile(location: String, change: (RecentFile) -> RecentFile) = update { data ->
        data.copy(recent = data.recent.map { if (it.location == location) change(it) else it })
    }

    private suspend fun update(change: (LibraryData) -> LibraryData) = lock.withLock {
        val next = change(mutableData.value)
        if (next == mutableData.value) return@withLock
        mutableData.value = next
        storage.write(json.encodeToString(next))
    }

    private companion object {
        const val MAX_RECENT = 50
        val json = Json { ignoreUnknownKeys = true }
    }
}
