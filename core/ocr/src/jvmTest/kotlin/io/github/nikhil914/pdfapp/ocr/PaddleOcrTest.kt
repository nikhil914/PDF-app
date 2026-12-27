package io.github.nikhil914.pdfapp.ocr

import io.github.nikhil914.pdfapp.assist.RecognizedPage
import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Uses the real models and the library that the Android app uses. */
class PaddleOcrTest {
    private val scan = ImageIO.read(javaClass.getResource("/scan.jpg"))

    private fun BufferedImage.toRaster(): RasterImage {
        val rgba = ByteArray(width * height * 4)
        for (y in 0 until height) for (x in 0 until width) {
            val color = getRGB(x, y)
            val at = (y * width + x) * 4
            rgba[at] = (color shr 16).toByte()
            rgba[at + 1] = (color shr 8).toByte()
            rgba[at + 2] = color.toByte()
            rgba[at + 3] = -1
        }
        return RasterImage(width, height, rgba)
    }

    private fun RecognizedPage.text() = lines.map { line -> line.words.joinToString(" ") { it.text } }

    @Test
    fun readsATiltedScan() = runBlocking {
        // Its makers offer no build for these. The desktop app does not use it, and has a test of its own.
        val system = System.getProperty("os.name") + " " + System.getProperty("os.arch")
        assumeTrue(system, !Regex("Windows.* aarch64|Mac.* x86_64").matches(system))
        val ocr = bundledOcr(OnnxJavaRuntime(2))
        val page = ocr.read(scan.toRaster(), 200 / 72f, emptyList())
        assertEquals(
            listOf(
                "Harbour Survey 1957",
                "The survey crew left the harbour at first light and",
                "followed the coast north. By noon the wind had turned.",
                "Größe der Küste: 1,284 m² für señor Muñoz.",
                "Rope, 20 m", "12.50", "Lantern", "108.00", "Total", "120.50",
            ),
            page.text(),
        )
        // The page is turned by one degree to the left about its middle.
        val coast = page.lines[2].words.single { it.text == "coast" }.box
        assertTrue(abs(coast.left - 247) < 8 && abs(coast.right - 313) < 8, "$coast")
        assertTrue(abs((coast.top + coast.bottom) / 2 - 241) < 8, "$coast")

        ocr.release()
        val blank = BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB).apply { createGraphics().fillRect(0, 0, 300, 200) }
        assertEquals(emptyList(), ocr.read(blank.toRaster(), 1f, emptyList()).lines)
        ocr.release()
    }
}
