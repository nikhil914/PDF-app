package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.editing.FileDraftStorage
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ReceivedFilesTest {
    private val folder = createTempDirectory("received").toFile()

    private fun reopened() = ReceivedFiles(FileDraftStorage(folder))

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun aLentFileCanBeReadAfterARestart() = runBlocking {
        reopened().keep("content://chat/7", PdfFile("Lease été.pdf", byteArrayOf(1, 2, 3)))
        reopened().keep("content://chat/7", PdfFile("Lease été.pdf", byteArrayOf(4, 5)))
        val file = assertNotNull(reopened().find("content://chat/7"))
        assertEquals("Lease été.pdf", file.name)
        assertContentEquals(byteArrayOf(4, 5), file.bytes)
        assertNull(reopened().find("content://chat/8"))
    }

    @Test
    fun onlyWhatIsStillNeededStays() = runBlocking {
        val files = reopened()
        for (id in 1..3) files.keep("content://chat/$id", PdfFile("$id.pdf", byteArrayOf(id.toByte())))
        files.keepOnly(listOf("content://chat/2", "content://elsewhere"))
        assertNull(files.find("content://chat/1"))
        assertNotNull(files.find("content://chat/2"))
        assertEquals(2, folder.list()?.size)
    }
}
