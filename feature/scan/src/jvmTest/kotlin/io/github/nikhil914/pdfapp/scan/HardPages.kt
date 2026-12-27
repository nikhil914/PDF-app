package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.Rect
import kotlin.random.Random

/**
 * Pages that are hard to read in a photo. Each one is drawn twice: as a camera would see it, and as
 * plain black print, which tells where every stroke belongs.
 */
internal enum class HardPage(
    private val paper: Int,
    private val inks: List<Int>,
    private val size: Float,
    private val dim: Float = 0.8f,
    private val noise: Int = 6,
    private val shadow: Boolean = false,
) {
    FaintReceipt(paper = 0xFFF1EFEA.toInt(), inks = listOf(0xFFB7B3AF.toInt()), size = 4f),
    Pencil(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFFA9A6A2.toInt()), size = 6f),
    SmallPrint(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFF2C2C2C.toInt()), size = 2.5f),
    HardShadow(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFF242424.toInt()), size = 4.4f, shadow = true),
    FaintInShadow(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFF9A9691.toInt()), size = 4.4f, shadow = true),
    Yellowed(paper = 0xFFD8BE8A.toInt(), inks = listOf(0xFF5B4428.toInt()), size = 4.4f),
    LowLight(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFF303030.toInt()), size = 4.4f, dim = 0.28f, noise = 12),
    ColouredInk(paper = 0xFFF6F3EC.toInt(), inks = listOf(0xFF2F62C4.toInt(), 0xFFC8373B.toInt(), 0xFF2F8A54.toInt(), 0xFF7FA6DA.toInt()), size = 5f);

    /** What is left of the photo once the sheet is cut out of it. */
    val scanned: RasterImage by lazy { checkNotNull(decodePhoto(photo(), 2800)).straighten(Photos.Tilted) }

    /** Black print on white at the size of [scanned]. */
    val print: RasterImage by lazy {
        val image = draw(scanned.width, scanned.height) { canvas ->
            canvas.clear(Color.WHITE)
            canvas.scale(scanned.width / 210f, scanned.height / 297f)
            write(canvas, listOf(Color.BLACK))
        }
        image
    }

    private fun write(canvas: Canvas, inks: List<Int>) {
        val font = Font(Photos.regular, size)
        var y = 24f
        var line = 0
        while (y < 285f) {
            canvas.drawString(TEXT[line % TEXT.size].take((230 / size).toInt()), 16f, y, font, Paint().apply { color = inks[line % inks.size]; isAntiAlias = true })
            y += size * 2.2f
            line++
        }
    }

    private fun photo(): ByteArray {
        val width = 2400
        val height = 3200
        val image = draw(width, height) { canvas ->
            canvas.clear(0xFF5B4636.toInt())
            // No small camera is quite sharp.
            canvas.saveLayer(null, Paint().apply { imageFilter = ImageFilter.makeBlur(0.9f, 0.9f, FilterTileMode.CLAMP) })
            canvas.concat(Photos.matrixTo(Photos.Tilted.corners.map { it.x * width to it.y * height }))
            canvas.drawRect(Rect.makeWH(210f, 297f), Paint().apply { color = paper })
            write(canvas, inks)
            canvas.restore()
            if (shadow) {
                // An arm that reaches over the sheet, with the edge a lamp gives it.
                val arm = PathBuilder().moveTo(0f, 900f).lineTo(2400f, 1500f).lineTo(2400f, 2500f).lineTo(0f, 1700f).closePath().detach()
                canvas.drawPath(arm, Paint().apply { color = 0x90000000.toInt(); isAntiAlias = true; imageFilter = ImageFilter.makeBlur(9f, 9f, FilterTileMode.DECAL) })
            }
            val light = (dim * 255).toInt()
            canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), Paint().apply { color = Color.makeRGB(light, light * 97 / 100, light * 88 / 100); blendMode = BlendMode.MULTIPLY })
        }
        val random = Random(11)
        for (at in image.rgba.indices) if (at and 3 != 3) image.rgba[at] = ((image.rgba[at].toInt() and 255) + random.nextInt(-noise, noise + 1)).coerceIn(0, 255).toByte()
        val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
        return checkNotNull(Image.makeRaster(info, image.rgba, width * 4).encodeToData(EncodedImageFormat.JPEG, 90)).bytes
    }

    private fun draw(width: Int, height: Int, content: (Canvas) -> Unit): RasterImage {
        val bitmap = Bitmap().apply { allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)) }
        content(Canvas(bitmap))
        return RasterImage(width, height, checkNotNull(bitmap.readPixels(bitmap.imageInfo, width * 4)))
    }

    private companion object {
        val TEXT = listOf(
            "Received with thanks from the reading room: 14 plates, 3 maps.",
            "Order 60718 of 9 March, two copies at 12.50 and one at 8.95.",
            "The ferry leaves pier 4 at 06:45, or at 7:15 when it is misty.",
            "Keep this slip. Without it nobody can fetch the box for you.",
        )
    }
}
