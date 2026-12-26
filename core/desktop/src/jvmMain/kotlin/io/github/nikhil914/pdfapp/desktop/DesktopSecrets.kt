package io.github.nikhil914.pdfapp.desktop

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.Win32Exception
import io.github.nikhil914.pdfapp.ai.SecretException
import io.github.nikhil914.pdfapp.ai.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The place this system keeps passwords in. [folder] is used where the system only encrypts. */
fun desktopSecrets(folder: File): SecretStore {
    val system = System.getProperty("os.name").lowercase()
    return when {
        system.startsWith("windows") -> WindowsSecrets(folder)
        system.startsWith("mac") -> MacSecrets()
        else -> LinuxSecrets()
    }
}

/** Files that Windows encrypts for the signed-in user. */
private class WindowsSecrets(private val folder: File) : SecretStore {
    private fun file(name: String) = folder.resolve(name.encodeToByteArray().toHexString() + ".key")

    override suspend fun read(name: String): String? = guarded {
        file(name).takeIf { it.isFile }?.let { Crypt32Util.cryptUnprotectData(it.readBytes()).decodeToString() }
    }

    override suspend fun write(name: String, secret: String) = guarded {
        folder.mkdirs()
        file(name).writeBytes(Crypt32Util.cryptProtectData(secret.encodeToByteArray()))
    }

    override suspend fun delete(name: String) = guarded {
        val file = file(name)
        if (file.exists() && !file.delete()) throw IOException("The file is in use")
    }

    private suspend fun <T> guarded(block: () -> T): T = runInterruptible(Dispatchers.IO) {
        try {
            block()
        } catch (failure: Win32Exception) {
            throw SecretException(REFUSED, failure)
        } catch (failure: IOException) {
            throw SecretException(REFUSED, failure)
        } catch (failure: LinkageError) {
            throw SecretException(REFUSED, failure)
        }
    }

    private companion object {
        const val REFUSED = "Windows could not protect or read the key."
    }
}

/** The login keychain, through the tool that comes with macOS. */
private class MacSecrets : SecretStore {
    override suspend fun read(name: String): String? {
        val result = run(listOf(TOOL, "find-generic-password", "-s", SERVICE, "-a", name, "-w"))
        return when (result.code) {
            0 -> result.output.trimEnd('\n')
            NOT_FOUND -> null
            else -> throw SecretException(REFUSED)
        }
    }

    override suspend fun write(name: String, secret: String) {
        require(secret.none { it.isISOControl() })
        // Commands are read from the input, because other programs can see the arguments of a process.
        val command = "add-generic-password -U -s ${quoted(SERVICE)} -a ${quoted(name)} -w ${quoted(secret)}\n"
        run(listOf(TOOL, "-i"), command)
        // This way of calling it does not report failures.
        if (read(name) != secret) throw SecretException(REFUSED)
    }

    override suspend fun delete(name: String) {
        val code = run(listOf(TOOL, "delete-generic-password", "-s", SERVICE, "-a", name)).code
        if (code != 0 && code != NOT_FOUND) throw SecretException(REFUSED)
    }

    private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private companion object {
        const val TOOL = "/usr/bin/security"
        const val NOT_FOUND = 44
        const val REFUSED = "The keychain could not store or read the key."
    }
}

/** GNOME Keyring, KWallet and others, through `secret-tool`. Many systems do not have it installed. */
private class LinuxSecrets : SecretStore {
    override suspend fun read(name: String): String? {
        val result = try {
            run(listOf(TOOL, "lookup") + attributes(name))
        } catch (_: SecretException) {
            return null
        }
        return result.output.takeIf { result.code == 0 && it.isNotEmpty() }
    }

    override suspend fun write(name: String, secret: String) {
        val result = run(listOf(TOOL, "store", "--label=$SERVICE: $name") + attributes(name), secret)
        if (result.code != 0) throw SecretException(MISSING)
    }

    override suspend fun delete(name: String) {
        if (read(name) != null && run(listOf(TOOL, "clear") + attributes(name)).code != 0) {
            throw SecretException("The password store did not remove the key.")
        }
    }

    private fun attributes(name: String) = listOf("application", "pdf-app", "host", name)

    private companion object {
        const val TOOL = "secret-tool"
    }
}

private class Result(val code: Int, val output: String)

private suspend fun run(command: List<String>, input: String = ""): Result = runInterruptible(Dispatchers.IO) {
    val process = try {
        ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    } catch (failure: IOException) {
        throw SecretException(MISSING, failure)
    }
    try {
        var output = ""
        val reader = thread(isDaemon = true) { output = runCatching { process.inputStream.readBytes().decodeToString() }.getOrDefault("") }
        try {
            process.outputStream.use { it.write(input.encodeToByteArray()) }
        } catch (_: IOException) {
            // It ended without reading, which its code tells.
        }
        // The system may be asking the user to unlock the store.
        if (!process.waitFor(2, TimeUnit.MINUTES)) throw SecretException("The password store did not answer.")
        reader.join()
        Result(process.exitValue(), output)
    } finally {
        process.destroyForcibly()
    }
}

private const val SERVICE = "PDF App"
private const val MISSING = "This system has no password store the app can use."
