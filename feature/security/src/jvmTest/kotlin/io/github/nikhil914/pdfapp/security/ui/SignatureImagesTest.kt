package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.dancing_script
import org.jetbrains.compose.resources.Font
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignatureImagesTest {
    @Test
    fun aTypedNameBecomesAPictureInHandwriting() {
        var measurer: TextMeasurer? = null
        var handwriting: TextStyle? = null
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            measurer = rememberTextMeasurer()
            handwriting = TextStyle(fontFamily = FontFamily(Font(Res.font.dancing_script)))
        }
        scene.render().close()
        val written = assertNotNull(measurer!!.signature("Ada Lovelace", handwriting!!, 0x1A3E9C))
        val plain = assertNotNull(measurer!!.signature("Ada Lovelace", TextStyle(fontFamily = FontFamily.SansSerif), 0x1A3E9C))
        assertNull(measurer!!.signature("  ", handwriting!!, 0))
        scene.close()
        assertTrue(written.aspectRatio > 2 && maxOf(written.width, written.height) <= PICTURE_LIMIT)
        assertTrue(kotlin.math.abs(written.aspectRatio - plain.aspectRatio) > 0.1f, "the handwriting font was not used")
        val solid = (0 until written.width * written.height).first { written.rgba[it * 4 + 3].toInt() and 255 == 255 }
        assertEquals(0x9C, written.rgba[solid * 4 + 2].toInt() and 255)
        save("signature-typed", written)
    }

    @Test
    fun aPhotoOfInkLosesItsPaper() {
        val photo = BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB)
        with(photo.createGraphics()) {
            color = Color(0xE8E4DA)
            fillRect(0, 0, 2000, 1000)
            color = Color(0x202040)
            fillRect(600, 400, 800, 100)
            dispose()
        }
        val png = ByteArrayOutputStream().also { ImageIO.write(photo, "png", it) }.toByteArray()
        val picture = assertNotNull(decodeImage(png)).toPicture(500)
        assertEquals(500 to 250, picture.width to picture.height)
        val ink = assertNotNull(picture.withoutPaper())
        assertEquals(200 to 25, ink.width to ink.height)
        assertEquals(25 to 200, ink.turned().let { it.width to it.height })
        assertNull(decodeImage("not a picture".encodeToByteArray()))
        assertNull(decodeImage(ByteArray(0)))
    }

    private fun save(name: String, art: SignatureArt.Picture) {
        val image = BufferedImage(art.width, art.height, BufferedImage.TYPE_INT_ARGB)
        for (index in 0 until art.width * art.height) {
            fun part(offset: Int) = art.rgba[index * 4 + offset].toInt() and 255
            image.setRGB(index % art.width, index / art.width, (part(3) shl 24) or (part(0) shl 16) or (part(1) shl 8) or part(2))
        }
        val folder = java.io.File("build/screenshots").apply { mkdirs() }
        ImageIO.write(image, "png", folder.resolve("$name.png"))
    }
}
