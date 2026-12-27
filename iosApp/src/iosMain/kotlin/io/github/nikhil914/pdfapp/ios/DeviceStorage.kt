@file:OptIn(ExperimentalForeignApi::class)

package io.github.nikhil914.pdfapp.ios

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.editing.DraftStorage
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

/** A folder only this app can see. Files are replaced in one step. */
internal class DeviceFolder(name: String) : DraftStorage {
    private val manager = NSFileManager.defaultManager
    private val path = "${NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first()}/$name"

    override suspend fun names(): List<String> = withContext(Dispatchers.IO) {
        manager.contentsOfDirectoryAtPath(path, null).orEmpty().filterIsInstance<String>()
    }

    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        NSData.dataWithContentsOfFile("$path/$name")?.toByteArray()
    }

    override suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        manager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        check(bytes.toNSData().writeToFile("$path/$name", atomically = true)) { "The device has no room left." }
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        manager.removeItemAtPath("$path/$name", null)
        Unit
    }
}

internal class DeviceText(private val folder: DeviceFolder, private val name: String) : TextStorage {
    override suspend fun read(): String? = folder.read(name)?.decodeToString()

    override suspend fun write(text: String) = folder.write(name, text.encodeToByteArray())
}

internal fun NSData.toByteArray(): ByteArray {
    val result = ByteArray(length.toInt())
    if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return result
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
