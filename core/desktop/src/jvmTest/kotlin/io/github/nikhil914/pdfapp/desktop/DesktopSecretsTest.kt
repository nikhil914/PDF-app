package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.ai.SecretException
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DesktopSecretsTest {
    private val folder = createTempDirectory("secrets").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun keepsReplacesAndRemovesAKey() = runBlocking {
        val secrets = desktopSecrets(folder)
        val name = "test-${System.nanoTime()}.example"
        try {
            secrets.write(name, "first")
        } catch (failure: SecretException) {
            // Linux build machines have no password store; the app then asks for the key each time.
            if (File.separatorChar == '/' && !System.getProperty("os.name").startsWith("Mac")) return@runBlocking
            throw failure
        }
        try {
            val secret = "sk-\"quoted\\ 'and' \$more"
            secrets.write(name, secret)
            assertEquals(secret, desktopSecrets(folder).read(name))
            folder.walk().filter { it.isFile }.forEach { assertFalse("quoted" in it.readBytes().decodeToString()) }
        } finally {
            secrets.delete(name)
        }
        assertNull(secrets.read(name))
        secrets.delete(name)
    }
}
