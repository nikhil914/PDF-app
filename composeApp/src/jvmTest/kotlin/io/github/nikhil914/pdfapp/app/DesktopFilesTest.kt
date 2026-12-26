package io.github.nikhil914.pdfapp.app

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class DesktopFilesTest {
    private val folder: File = createTempDirectory("files").toFile()
    private val files = DesktopFiles()

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun writingReplacesTheFileAndLeavesNothingBehind() = runBlocking {
        val file = folder.resolve("a.pdf").apply { writeText("old") }
        val before = files.version(file.path)
        files.write(file.path, "newer".toByteArray())
        assertEquals("newer", file.readText())
        assertNotEquals(before, files.version(file.path))
        assertEquals(listOf("a.pdf"), folder.list().orEmpty().toList())
    }

    @Test
    fun aReadOnlyFileIsLeftAlone() = runBlocking {
        val file = folder.resolve("a.pdf").apply { writeText("old") }
        // Root may write anything, so there is nothing to test then.
        if (!file.setReadOnly() || file.canWrite()) return@runBlocking
        assertFailsWith<FileAccessException> { files.write(file.path, byteArrayOf(1)) }
        assertEquals("old", file.readText())
    }

    @Test
    fun newFilesTakeAFreeName() = runBlocking {
        folder.resolve("a.pdf").writeText("old")
        val made = files.create(folder.path, "a.pdf", byteArrayOf(7))
        assertEquals("a (2).pdf", File(made).name)
        assertContentEquals(byteArrayOf(7), File(made).readBytes())
        assertEquals("old", folder.resolve("a.pdf").readText())
    }
}
