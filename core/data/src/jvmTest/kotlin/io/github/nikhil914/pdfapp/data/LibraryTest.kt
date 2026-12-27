package io.github.nikhil914.pdfapp.data

import io.github.nikhil914.pdfapp.domain.ReadingMode
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryTest {
    private val folder = createTempDirectory("library").toFile()
    private val file = File(folder, "nested/library.json")

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private suspend fun reopened() = Library(FileTextStorage(file)).also { it.load() }

    @Test
    fun remembersPositionBookmarksAndSettings() = runTest {
        val library = reopened()
        library.opened("/a.pdf", "a.pdf", 10, now = 1)
        library.opened("/b.pdf", "b.pdf", 20, now = 2)
        library.setPage("/a.pdf", 7)
        library.setBookmarks("/a.pdf", listOf(5, 2, 5))
        library.setSettings(ReaderSettings(readingMode = ReadingMode.Sepia))
        library.setAppearance(Appearance(ThemeChoice.Dark, reduceMotion = true))

        val again = reopened()
        assertEquals(listOf("/b.pdf", "/a.pdf"), again.data.value.recent.map { it.location })
        assertEquals(7, again.find("/a.pdf")?.page)
        assertEquals(listOf(2, 5), again.find("/a.pdf")?.bookmarks)
        assertEquals(ReadingMode.Sepia, again.data.value.settings.readingMode)
        assertEquals(Appearance(ThemeChoice.Dark, reduceMotion = true), again.data.value.appearance)
        assertEquals(1, file.parentFile.listFiles()?.size)
    }

    @Test
    fun reopeningKeepsThePositionAndMovesTheFileToTheTop() = runTest {
        val library = reopened()
        library.opened("/a.pdf", "a.pdf", 10, now = 1)
        library.setPage("/a.pdf", 4)
        library.opened("/b.pdf", "b.pdf", 5, now = 2)
        library.opened("/a.pdf", "a.pdf", 10, now = 3)
        assertEquals("/a.pdf", library.data.value.recent.first().location)
        assertEquals(4, library.find("/a.pdf")?.page)
        assertEquals(2, library.data.value.recent.size)
    }

    @Test
    fun aFileComesBackWhereItWas() = runTest {
        val library = reopened()
        for ((index, name) in listOf("a", "b", "c").withIndex()) library.opened("/$name.pdf", "$name.pdf", 10, now = index.toLong())
        library.setPage("/b.pdf", 6)
        val file = library.find("/b.pdf")!!
        library.forget("/b.pdf")
        assertEquals(listOf("/c.pdf", "/a.pdf"), library.data.value.recent.map { it.location })
        library.restore(file, 1)
        library.restore(file, 0)
        assertEquals(listOf("/c.pdf", "/b.pdf", "/a.pdf"), reopened().data.value.recent.map { it.location })
        assertEquals(6, library.find("/b.pdf")?.page)
    }

    @Test
    fun favouritesAreNeverPushedOut() = runTest {
        val library = reopened()
        library.opened("/kept.pdf", "kept.pdf", 10, now = 0)
        library.setFavourite("/kept.pdf", true)
        repeat(80) { library.opened("/$it.pdf", "$it.pdf", 10, now = it + 1L) }
        assertEquals("/kept.pdf", library.data.value.recent.last().location)
        assertEquals(51, library.data.value.recent.size)
        library.opened("/kept.pdf", "kept.pdf", 10, now = 100, locked = true)
        assertEquals(true, library.find("/kept.pdf")?.let { it.favourite && it.locked })
    }

    @Test
    fun filesFromEarlierVersionsStillOpen() = runTest {
        file.parentFile.mkdirs()
        file.writeText("""{"recent":[{"location":"/a.pdf","name":"a.pdf","openedAt":1,"page":3,"pageCount":9}]}""")
        val data = reopened().data.value
        assertEquals(3, data.recent.single().page)
        assertEquals(HomeSettings(), data.home)
    }

    @Test
    fun aCorruptFileStartsEmpty() = runTest {
        file.parentFile.mkdirs()
        file.writeText("{ not json")
        assertEquals(LibraryData(), reopened().data.value)
    }
}
