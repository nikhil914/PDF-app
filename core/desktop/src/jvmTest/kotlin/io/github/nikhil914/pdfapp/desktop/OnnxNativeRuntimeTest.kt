package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.engine.RasterImage
import io.github.nikhil914.pdfapp.ocr.bundledOcr
import kotlinx.coroutines.runBlocking
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OnnxNativeRuntimeTest {
    @Test
    fun readsAScan() = runBlocking {
        val scan = ImageIO.read(File("../ocr/src/jvmTest/resources/scan.jpg"))
        val rgba = ByteArray(scan.width * scan.height * 4) { index ->
            val color = scan.getRGB(index / 4 % scan.width, index / 4 / scan.width)
            if (index % 4 == 3) -1 else (color shr (16 - index % 4 * 8)).toByte()
        }
        val ocr = bundledOcr(OnnxNativeRuntime(2))
        repeat(2) {
            val lines = ocr.read(RasterImage(scan.width, scan.height, rgba), 200 / 72f, emptyList()).lines
            assertEquals("Größe der Küste: 1,284 m² für señor Muñoz.", lines[3].words.joinToString(" ") { it.text })
            ocr.release()
        }
    }

    @Test
    fun explainsWhatIsWrongWithAModel() {
        val failure = assertFailsWith<IllegalStateException> { OnnxNativeRuntime(1).load(ByteArray(100) { 7 }) }
        assertEquals(true, failure.message.orEmpty().isNotBlank())
    }
}
