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

        val again = reopened()
        assertEquals(listOf("/b.pdf", "/a.pdf"), again.data.value.recent.map { it.location })
        assertEquals(7, again.find("/a.pdf")?.page)
        assertEquals(listOf(2, 5), again.find("/a.pdf")?.bookmarks)
        assertEquals(ReadingMode.Sepia, again.data.value.settings.readingMode)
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
    fun aCorruptFileStartsEmpty() = runTest {
        file.parentFile.mkdirs()
        file.writeText("{ not json")
        assertEquals(LibraryData(), reopened().data.value)
    }
}
