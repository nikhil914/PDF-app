package io.github.nikhil914.pdfapp.ocr

import io.github.nikhil914.pdfapp.assist.AssistException
import io.github.nikhil914.pdfapp.assist.OcrProvider
import io.github.nikhil914.pdfapp.assist.RecognizedPage
import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reads printed text on this device with the PP-OCR models: one network finds the lines, another
 * reads them. The second knows all its [languages] at once, so none has to be chosen.
 */
class PaddleOcr(
    private val runtime: NetworkRuntime,
    private val finderModel: () -> ByteArray,
    private val readerModel: () -> ByteArray,
) : OcrProvider {
    private class Loaded(val networks: List<Network>, val finder: LineFinder, val reader: LineReader)

    private val lock = Mutex()
    private var loaded: Loaded? = null

    override val name = "PP-OCRv6"
    override val sendsDataAway = false

    override suspend fun languages(): List<String> = LANGUAGES

    override suspend fun read(image: RasterImage, pixelsPerPoint: Float, languages: List<String>): RecognizedPage = lock.withLock {
        withContext(Dispatchers.Default) {
            try {
                val networks = loaded ?: load().also { loaded = it }
                val lines = inReadingOrder(networks.finder.find(image).filterNot { it.standsUpright })
                RecognizedPage(
                    lines.mapNotNull { line ->
                        ensureActive()
                        networks.reader.read(image, line)
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                throw AssistException("The text could not be recognized: ${failure.message}", failure)
            } catch (failure: LinkageError) {
                throw AssistException("Text recognition does not run on this device.", failure)
            } catch (failure: OutOfMemoryError) {
                throw AssistException("There is not enough memory to recognize text.", failure)
            }
        }
    }

    override suspend fun release() = withContext(NonCancellable) {
        lock.withLock {
            loaded?.networks?.forEach(Network::close)
            loaded = null
        }
    }

    private fun load(): Loaded {
        val finder = runtime.load(finderModel())
        val reader = try {
            runtime.load(readerModel())
        } catch (failure: Throwable) {
            finder.close()
            throw failure
        }
        return Loaded(listOf(finder, reader), LineFinder(finder), LineReader(reader))
    }

    /** Text that runs up or down the page, which the network cannot read. */
    private val LineBox.standsUpright: Boolean get() = height > length * 2

    private companion object {
        val LANGUAGES = listOf(
            "en", "zh-Hans", "zh-Hant", "ja", "af", "az", "bs", "ca", "cs", "cy", "da", "de", "es", "et", "eu", "fi", "fr", "ga", "gl",
            "hr", "hu", "id", "is", "it", "la", "lb", "lt", "lv", "mi", "ms", "mt", "nl", "no", "oc", "pl", "pt", "ro", "sk", "sl", "sq",
            "sv", "sw", "tl", "tr", "uz", "vi",
        )
    }
}
