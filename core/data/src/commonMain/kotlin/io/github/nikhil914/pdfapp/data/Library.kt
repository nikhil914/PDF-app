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
    val favourite: Boolean = false,
    /** It opens only with a password, so nothing of its content may be shown before. */
    val locked: Boolean = false,
)

enum class FileOrder { LastOpened, Name }

/** How the start page shows the recent files. */
@Serializable
data class HomeSettings(val order: FileOrder = FileOrder.LastOpened, val asList: Boolean = false)

enum class ThemeChoice { System, Light, Dark }

/** How the app itself looks and moves. */
@Serializable
data class Appearance(val theme: ThemeChoice = ThemeChoice.System, val reduceMotion: Boolean = false)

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
    val home: HomeSettings = HomeSettings(),
    val appearance: Appearance = Appearance(),
    /** The introduction was seen, or a file was opened without it. */
    val introduced: Boolean = false,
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

    suspend fun opened(location: String, name: String, pageCount: Int, now: Long, locked: Boolean = false) = update { data ->
        val known = data.recent.find { it.location == location } ?: RecentFile(location, name, now)
        val entry = known.copy(name = name, openedAt = now, pageCount = pageCount, locked = locked)
        val files = listOf(entry) + data.recent.filter { it.location != location }
        // Favourites stay, however long ago they were opened.
        data.copy(recent = files.filterIndexed { index, file -> index < MAX_RECENT || file.favourite }, introduced = true)
    }

    suspend fun setPage(location: String, page: Int) = updateFile(location) { it.copy(page = page) }

    suspend fun setBookmarks(location: String, pages: List<Int>) =
        updateFile(location) { it.copy(bookmarks = pages.distinct().sorted()) }

    suspend fun forget(location: String) = update { data ->
        data.copy(recent = data.recent.filter { it.location != location })
    }

    /** Puts back what [forget] took away, unless the file has been opened again since. */
    suspend fun restore(file: RecentFile, index: Int) = update { data ->
        if (data.recent.any { it.location == file.location }) return@update data
        data.copy(recent = data.recent.toMutableList().apply { add(index.coerceIn(0, size), file) })
    }

    suspend fun setFavourite(location: String, favourite: Boolean) = updateFile(location) { it.copy(favourite = favourite) }

    suspend fun setLocked(location: String, locked: Boolean) = updateFile(location) { it.copy(locked = locked) }

    suspend fun setHome(home: HomeSettings) = update { it.copy(home = home) }

    suspend fun setAppearance(appearance: Appearance) = update { it.copy(appearance = appearance) }

    suspend fun setIntroduced() = update { it.copy(introduced = true) }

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
