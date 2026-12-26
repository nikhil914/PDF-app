package io.github.nikhil914.pdfapp.engine.kite

import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.w3c.fetch.Response
import kotlin.random.Random

internal actual val secureRandom: Random = object : Random() {
    override fun nextBits(bitCount: Int): Int = if (bitCount == 0) 0 else randomInt() ushr (32 - bitCount)
}

internal actual fun currentTimeMillis(): Long = now().toLong()

/** The page is served together with the fonts. */
internal actual suspend fun readFontFile(name: String): ByteArray {
    try {
        val response: Response = window.fetch("fonts/$name").await()
        check(response.ok) { "missing font $name" }
        val content: ArrayBuffer = response.arrayBuffer().await()
        return Int8Array(content).toByteArray()
    } catch (failure: JsException) {
        throw IllegalStateException("The font $name could not be loaded", failure)
    }
}

private fun randomInt(): Int = js("crypto.getRandomValues(new Int32Array(1))[0]")

private fun now(): Double = js("Date.now()")
