package io.github.nikhil914.pdfapp.engine.kite

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.posix.arc4random
import platform.posix.memcpy
import kotlin.random.Random

internal actual val secureRandom: Random = object : Random() {
    override fun nextBits(bitCount: Int): Int = if (bitCount == 0) 0 else arc4random().toInt() ushr (32 - bitCount)
}

internal actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun readFontFile(name: String): ByteArray {
    val path = checkNotNull(NSBundle.mainBundle.pathForResource(name, null)) { "missing font $name" }
    val data = checkNotNull(NSData.dataWithContentsOfFile(path)) { "unreadable font $name" }
    val bytes = ByteArray(data.length.toInt())
    bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
    return bytes
}
