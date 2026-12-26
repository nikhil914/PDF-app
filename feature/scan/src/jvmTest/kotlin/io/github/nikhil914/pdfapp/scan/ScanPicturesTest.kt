package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import java.util.Base64
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ScanPicturesTest {
    private fun photo(bytes: ByteArray = Photos.jpeg(), side: Int = 1600) = assertNotNull(decodePhoto(bytes, side))

    @Test
    fun aTiltedSheetIsFound() {
        assertTrue(photo(side = 256).findSheet().isNear(Photos.Tilted, 0.015f), "${photo(side = 256).findSheet()}")
        val turned = Quad(Corner(0.45f, 0.10f), Corner(0.92f, 0.38f), Corner(0.55f, 0.90f), Corner(0.08f, 0.60f))
        val found = photo(Photos.jpeg(turned), 256).findSheet()
        // Which corner comes first cannot be told from the shape alone.
        assertTrue((0..3).any { found.turned(it).isNear(turned, 0.02f) }, "$found")
    }

    @Test
    fun withoutAClearSheetThePhotoStaysWhole() {
        assertEquals(Quad.Whole, photo(Photos.jpeg(table = 0xFFF4F4F4.toInt(), shadow = false), 256).findSheet())
        assertEquals(Quad.Whole, photo(Photos.jpeg(Quad.Whole), 256).findSheet())
        assertEquals(Quad.Whole, RasterImage(300, 200, ByteArray(300 * 200 * 4)).findSheet())
        assertEquals(Quad.Whole, RasterImage(3, 2, ByteArray(24)).findSheet())
    }

    @Test
    fun aSheetIsStraightened() {
        val page = photo().straighten(Photos.Tilted)
        Photos.save("scan-straight", page)
        assertEquals(1.4142f, page.height.toFloat() / page.width, 0.01f)
        val (red, green) = page.at(80f / 210, 27f / 297)
        assertTrue(red > 120 && green < 80, "the bar is not where it was printed")
        val (blueRed, _, blue) = page.at(160f / 210, 256f / 297)
        assertTrue(blue > blueRed + 40, "the box is not where it was printed")
        // Paper right up to the edges, and none of the table.
        for ((x, y) in listOf(0.01f to 0.01f, 0.99f to 0.01f, 0.01f to 0.99f, 0.5f to 0.99f)) {
            val (r, _, b) = page.at(x, y)
            assertTrue(abs(r - b) < 25, "table shows at $x, $y")
        }
    }

    @Test
    fun turningPutsTheNextCornerFirst() {
        val upright = photo().straighten(Photos.Tilted)
        val turned = photo().straighten(Photos.Tilted, 1)
        assertEquals(upright.width to upright.height, turned.height to turned.width)
        // Clockwise, the top goes to the right.
        assertTrue(turned.at(1 - 27f / 297, 80f / 210).let { (red, green) -> red > 120 && green < 80 })
        val photo = photo()
        assertSame(photo, photo.straighten(Quad.Whole, 4))
        assertEquals(1600 to 1200, photo.straighten(Quad.Whole, 3).let { it.width to it.height })
    }

    @Test
    fun filtersTakeTheShadowAway() {
        val page = photo().straighten(Photos.Tilted)
        assertTrue(page.at(0.95f, 0.98f)[0] < 190, "the photo has no shadow to remove")
        for (filter in ScanFilter.entries) Photos.save("scan-${filter.name.lowercase()}", page.filtered(filter))
        for (filter in listOf(ScanFilter.Colour, ScanFilter.Grey, ScanFilter.BlackAndWhite)) {
            val clean = page.filtered(filter)
            for ((x, y) in listOf(0.03f to 0.03f, 0.95f to 0.98f, 0.5f to 0.98f, 0.97f to 0.5f)) {
                assertTrue(clean.at(x, y).all { it > 235 }, "$filter leaves ${clean.at(x, y)} at $x, $y")
            }
            assertTrue(clean.at(31f / 210, 51.5f / 297).all { it < 90 }, "$filter bleaches the text")
        }
        val (red, green, blue) = page.filtered(ScanFilter.Colour).at(160f / 210, 256f / 297)
        assertTrue(blue > red + 60 && green < 140, "the box lost its colour")
        val grey = page.filtered(ScanFilter.Grey).at(160f / 210, 256f / 297)
        assertEquals(1, grey.toSet().size)
        assertSame(page, page.filtered(ScanFilter.Original))
    }

    @Test
    fun everyFilterOnOneLetter() {
        val start = System.nanoTime()
        val letter = photo(Photos.letter(), 2800).straighten(Photos.Tilted)
        println("decode and cut ${letter.width} x ${letter.height}: ${(System.nanoTime() - start) / 1_000_000} ms")
        for (filter in ScanFilter.entries) {
            val from = System.nanoTime()
            val clean = letter.filtered(filter)
            println("$filter: ${(System.nanoTime() - from) / 1_000_000} ms")
            Photos.save("letter-${filter.name.lowercase()}", clean)
        }
        val picture = photo(Photos.picture(), 1200).straighten(Photos.Tilted)
        Photos.save("picture-original", picture)
        Photos.save("picture-auto", picture.filtered(ScanFilter.Auto))
    }

    @Test
    fun photosAreReadUprightAndSmall() {
        assertEquals(600 to 800, photo(side = 800).let { it.width to it.height })
        // The camera was turned: the file lies on its side and says so.
        val sideways = photo(withOrientation(Photos.jpeg(shadow = false), 6), 800)
        assertEquals(800 to 600, sideways.width to sideways.height)
        val plain = photo(Photos.jpeg(shadow = false), 800)
        val expected = plain.straighten(Quad.Whole, 1)
        assertTrue(listOf(0.2f to 0.2f, 0.7f to 0.4f, 0.4f to 0.8f).all { (x, y) -> abs(expected.at(x, y)[0] - sideways.at(x, y)[0]) < 20 })
        assertNull(decodePhoto("not a picture".encodeToByteArray(), 800))
        assertNull(decodePhoto(ByteArray(0), 800))
        // One transparent pixel.
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
        assertEquals(1, photo(Base64.getDecoder().decode(png)).width)
    }

    @Test
    fun cornersCannotFoldASheet() {
        val quad = Photos.Tilted
        assertEquals(Corner(0f, 0.1f), quad.move(0, -1f, 0.1f).topLeft)
        assertEquals(quad, quad.move(0, 0.9f, 0.9f), "the corner went past the opposite one")
        assertEquals(quad, quad.turned(4))
        assertEquals(quad.bottomLeft, quad.turned(1).topLeft)
        assertTrue(Quad.Whole.isUsable && !Quad.Whole.turned(0).copy(topRight = Corner(0f, 1f)).isUsable)
    }

    /** Puts a minimal Exif block that holds only [orientation] into a JPEG. */
    private fun withOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val tiff = intArrayOf(0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation, 0, 0, 0, 0, 0, 0)
        val block = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + ByteArray(tiff.size) { tiff[it].toByte() }
        val length = block.size + 2
        return jpeg.copyOf(2) + byteArrayOf(-1, 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + block + jpeg.copyOfRange(2, jpeg.size)
    }
}
