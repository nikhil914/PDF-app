package io.github.nikhil914.pdfapp.desktop

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.concurrent.thread

/**
 * Lets one process per user own the app. The system starts a new process for every double-clicked
 * file, and each later one hands its files to the first through a socket in the user's own folder.
 */
class SingleInstance private constructor(
    private val lock: FileChannel?,
    private val server: ServerSocketChannel?,
) : AutoCloseable {
    /** [onFiles] runs on a background thread, with an empty list when the app was only started again. */
    fun listen(onFiles: (List<String>) -> Unit) {
        val server = server ?: return
        thread(name = "single-instance", isDaemon = true) {
            while (server.isOpen) {
                try {
                    server.accept().use { onFiles(receive(it)) }
                } catch (_: IOException) {
                    // The other process went away, or this one is closing.
                }
            }
        }
    }

    override fun close() {
        server?.close()
        lock?.close()
    }

    companion object {
        /** Null when another process took [files], so this one should exit. */
        fun claim(folder: File, files: List<String>): SingleInstance? {
            val address = UnixDomainSocketAddress.of(folder.toPath().resolve("instance.sock"))
            val lock = try {
                Files.createDirectories(folder.toPath())
                FileChannel.open(folder.toPath().resolve("instance.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            } catch (_: IOException) {
                return SingleInstance(null, null)
            }
            repeat(ATTEMPTS) {
                val owned = try {
                    lock.tryLock() != null
                } catch (_: IOException) {
                    // Some network folders cannot lock.
                    return SingleInstance(lock, null)
                }
                if (owned) return SingleInstance(lock, bind(address))
                if (send(address, files)) {
                    lock.close()
                    return null
                }
                // The first process may still be starting.
                Thread.sleep(PAUSE)
            }
            return SingleInstance(lock, null)
        }

        /** Null when sockets do not work here, which costs only the hand-over. */
        private fun bind(address: UnixDomainSocketAddress): ServerSocketChannel? {
            var server: ServerSocketChannel? = null
            return try {
                // Left behind by a crash. The lock proves nobody is using it.
                Files.deleteIfExists(address.path)
                server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                server.bind(address)
            } catch (_: IOException) {
                server?.close()
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        }

        private fun send(address: UnixDomainSocketAddress, files: List<String>): Boolean = try {
            SocketChannel.open(address).use { channel ->
                val output = DataOutputStream(Channels.newOutputStream(channel).buffered())
                output.writeInt(files.size)
                files.forEach(output::writeUTF)
                output.flush()
                Channels.newInputStream(channel).read() == RECEIVED
            }
        } catch (_: IOException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }

        private fun receive(channel: SocketChannel): List<String> {
            val input = DataInputStream(Channels.newInputStream(channel).buffered())
            val count = input.readInt()
            if (count !in 0..MAX_FILES) throw IOException("bad request")
            val files = List(count) { input.readUTF() }
            Channels.newOutputStream(channel).write(RECEIVED)
            return files
        }

        private const val ATTEMPTS = 20
        private const val PAUSE = 100L
        private const val RECEIVED = 1
        private const val MAX_FILES = 10_000
    }
}
