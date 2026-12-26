package io.github.nikhil914.pdfapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlin.concurrent.thread

/** Works the same on desktop and Android without another library. */
class UrlConnectionHttp(private val readTimeout: Int = READ_TIMEOUT) : AiHttp {
    override suspend fun get(url: String, headers: Map<String, String>): String = runInterruptible(Dispatchers.IO) {
        failing {
            val connection = open(url, headers)
            connection.readTimeout = minOf(readTimeout, LIST_TIMEOUT)
            try {
                connection.checked().use { it.readBytes().decodeToString() }
            } finally {
                connection.disconnect()
            }
        }
    }

    override fun post(url: String, headers: Map<String, String>, body: String): Flow<String> = callbackFlow {
        val connection = failing { open(url, headers) }
        // A blocked read cannot be cancelled, so it gets a thread that nobody has to wait for.
        thread(name = "ai-answer", isDaemon = true) {
            try {
                failing {
                    val bytes = body.toByteArray()
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("Accept", "text/event-stream")
                    // Also stops Java from quietly sending, and the user from paying for, the request twice.
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                    connection.checked().bufferedReader().useLines { lines ->
                        for (line in lines) if (trySendBlocking(line).isFailure) break
                    }
                }
                close()
            } catch (failure: HttpFailure) {
                close(failure)
            } finally {
                connection.disconnect()
            }
        }
        awaitClose {
            // Closing can wait for the read it is meant to end.
            thread(name = "ai-stop", isDaemon = true) { connection.disconnect() }
        }
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = CONNECT_TIMEOUT
        connection.readTimeout = readTimeout
        headers.forEach(connection::setRequestProperty)
        return connection
    }

    private fun HttpURLConnection.checked(): InputStream {
        val status = responseCode
        if (status in 200..299) return inputStream
        val body = errorStream?.use { it.readNBytesCompat(MAX_ERROR) }.orEmpty()
        throw HttpFailure(status, body)
    }

    /** `readNBytes` is missing on older Android versions. */
    private fun InputStream.readNBytesCompat(limit: Int): String {
        val bytes = ByteArray(limit)
        var size = 0
        while (size < limit) {
            val read = read(bytes, size, limit - size)
            if (read < 0) break
            size += read
        }
        return bytes.decodeToString(0, size)
    }

    private inline fun <T> failing(block: () -> T): T = try {
        block()
    } catch (failure: IOException) {
        throw HttpFailure(null, cause = failure)
    } catch (failure: RuntimeException) {
        // For a bad address, and for connections that are closed while they are read.
        throw HttpFailure(null, cause = failure)
    }

    private companion object {
        const val CONNECT_TIMEOUT = 20_000

        /** Models may think for minutes before the first word. */
        const val READ_TIMEOUT = 600_000
        const val LIST_TIMEOUT = 30_000
        const val MAX_ERROR = 20_000
    }
}
