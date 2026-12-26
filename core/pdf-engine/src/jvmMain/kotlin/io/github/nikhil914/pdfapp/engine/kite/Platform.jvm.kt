package io.github.nikhil914.pdfapp.engine.kite

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

internal actual val secureRandom: Random = SecureRandom().asKotlinRandom()

internal actual fun currentTimeMillis(): Long = System.currentTimeMillis()

internal actual suspend fun readFontFile(name: String): ByteArray = withContext(Dispatchers.IO) {
    checkNotNull(MarkFont::class.java.getResourceAsStream("/fonts/$name")) { "missing font $name" }.use { it.readBytes() }
}
