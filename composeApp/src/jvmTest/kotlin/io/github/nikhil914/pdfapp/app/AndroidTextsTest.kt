package io.github.nikhil914.pdfapp.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AndroidTextsTest {
    /** Without the setting a module builds and runs on a computer, and Android closes at its first text. */
    @Test
    fun everyModuleWithTextsPacksThemIntoTheAndroidApp() {
        val modules = File("..").walk()
            .onEnter { it.name != "build" && !it.name.startsWith(".git") && it.name != ".gradle" }
            .filter { it.name == "build.gradle.kts" }
            .filter { script -> script.resolveSibling("src").listFiles().orEmpty().any { it.resolve("composeResources").isDirectory } }
            .toList()
        assertTrue(modules.size > 1, "found no modules in ${File("..").canonicalPath}")
        val missing = modules.filterNot { Regex("""androidResources\s*\{\s*enable\s*=\s*true""").containsMatchIn(it.readText()) }
        assertEquals(emptyList(), missing.map { it.parentFile.name })
    }
}
