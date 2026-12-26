package io.github.nikhil914.pdfapp.desktop

import java.io.File
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** File locks belong to a process, so the second launch really is one. */
class SingleInstanceTest {
    private val folder = Files.createTempDirectory("instance").toFile()

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private fun launch(vararg files: String): String {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val command = listOf(java, "-cp", System.getProperty("java.class.path"), SecondLaunch::class.java.name, folder.path)
        val process = ProcessBuilder(command + files).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        return process.inputStream.bufferedReader().readText().trim()
    }

    @Test
    fun laterLaunchesHandOverTheirFiles() {
        val received = LinkedBlockingQueue<List<String>>()
        assertNotNull(SingleInstance.claim(folder, emptyList())).use { first ->
            first.listen(received::add)
            assertEquals("handed over", launch("/tmp/first page.pdf", "/tmp/second.pdf"))
            assertEquals(listOf("/tmp/first page.pdf", "/tmp/second.pdf"), received.poll(5, TimeUnit.SECONDS))
            assertEquals("handed over", launch())
            assertEquals(emptyList(), received.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun aCrashDoesNotBlockTheNextLaunch() {
        folder.resolve("instance.sock").writeText("stale")
        assertEquals("first", launch("/tmp/a.pdf"))
        assertEquals("first", launch("/tmp/a.pdf"))
    }
}

internal object SecondLaunch {
    @JvmStatic
    fun main(args: Array<String>) {
        val instance = SingleInstance.claim(File(args.first()), args.drop(1))
        println(if (instance == null) "handed over" else "first")
    }
}
