package io.github.nikhil914.pdfapp.desktop

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Lets one process per user own the app. The system starts a new process for every double-clicked
 * file, and each later one hands its files to the first through a socket in the user's own folder.
 * Windows redirects that folder for Store apps, where such a socket cannot be reached, so the first
 * then listens on a loopback port and leaves its number, with a key, in the folder instead.
 */
class SingleInstance private constructor(
    private val lock: FileChannel?,
    private val server: ServerSocketChannel?,
    private val key: String = "",
) : AutoCloseable {
    /** [onFiles] runs on a background thread, with an empty list when the app was only started again. */
    fun listen(onFiles: (List<String>) -> Unit) {
        val server = server ?: return
        thread(name = "single-instance", isDaemon = true) {
            while (server.isOpen) {
                try {
                    server.accept().use { onFiles(receive(it, key)) }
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
                if (owned) return listening(lock, folder)
                if (sendToSocket(folder, files) || sendToPort(folder, files)) {
                    lock.close()
                    return null
                }
                // The first process may still be starting.
                Thread.sleep(PAUSE)
            }
            return SingleInstance(lock, null)
        }

        private fun socket(folder: File) = folder.toPath().resolve("instance.sock")

        private fun port(folder: File) = folder.toPath().resolve("instance.port")

        /** Without any server only the hand-over is lost. */
        private fun listening(lock: FileChannel, folder: File): SingleInstance {
            try {
                // Left behind by a crash. The lock proves nobody is using them.
                Files.deleteIfExists(socket(folder))
                Files.deleteIfExists(port(folder))
            } catch (_: IOException) {
                return SingleInstance(lock, null)
            }
            bindSocket(folder)?.let { return SingleInstance(lock, it) }
            val key = UUID.randomUUID().toString()
            return SingleInstance(lock, bindPort(folder, key), key)
        }

        private fun bindSocket(folder: File): ServerSocketChannel? {
            var server: ServerSocketChannel? = null
            return try {
                val address = UnixDomainSocketAddress.of(socket(folder))
                server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                server.bind(address)
                // In a redirected folder binding works and connecting does not.
                SocketChannel.open(address).close()
                server
            } catch (_: IOException) {
                server?.close()
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        }

        private fun bindPort(folder: File, key: String): ServerSocketChannel? {
            var server: ServerSocketChannel? = null
            return try {
                server = ServerSocketChannel.open().bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                val file = Files.createFile(port(folder)).toFile()
                file.setReadable(false, false)
                file.setReadable(true, true)
                file.writeText("${(server.localAddress as InetSocketAddress).port} $key")
                server
            } catch (_: IOException) {
                server?.close()
                null
            }
        }

        private fun sendToSocket(folder: File, files: List<String>): Boolean = try {
            send(UnixDomainSocketAddress.of(socket(folder)), "", files)
        } catch (_: UnsupportedOperationException) {
            false
        }

        private fun sendToPort(folder: File, files: List<String>): Boolean {
            val (number, key) = try {
                Files.readString(port(folder)).split(' ').takeIf { it.size == 2 } ?: return false
            } catch (_: IOException) {
                return false
            }
            return send(InetSocketAddress(InetAddress.getLoopbackAddress(), number.toIntOrNull() ?: return false), key, files)
        }

        private fun send(address: SocketAddress, key: String, files: List<String>): Boolean = try {
            SocketChannel.open(address).use { channel ->
                val output = DataOutputStream(Channels.newOutputStream(channel).buffered())
                output.writeUTF(key)
                output.writeInt(files.size)
                files.forEach(output::writeUTF)
                output.flush()
                Channels.newInputStream(channel).read() == RECEIVED
            }
        } catch (_: IOException) {
            false
        }

        private fun receive(channel: SocketChannel, key: String): List<String> {
            val input = DataInputStream(Channels.newInputStream(channel).buffered())
            if (input.readUTF() != key) throw IOException("wrong key")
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
