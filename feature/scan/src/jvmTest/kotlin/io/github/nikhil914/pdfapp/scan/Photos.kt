package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Typeface
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/** Photos of a printed A4 sheet on a table, made without a camera. */
internal object Photos {
    /** Where a sheet lies that is seen at an angle. */
    val Tilted = Quad(Corner(0.20f, 0.06f), Corner(0.78f, 0.09f), Corner(0.88f, 0.93f), Corner(0.08f, 0.90f))

    /** The front of a letter with everything a filter can spoil: small print, pencil, colours, a picture and a crease. */
    fun letter(): ByteArray = jpeg(width = 2400, height = 3200, noise = true, content = ::writeLetter)

    /** A colour picture that fills the sheet. */
    fun picture(): ByteArray = jpeg(noise = true) { drawLandscape(it, Rect.makeWH(210f, 297f)) }

    fun jpeg(sheet: Quad = Tilted, width: Int = 1200, height: Int = 1600, shadow: Boolean = true, table: Int = 0xFF5B4636.toInt(), noise: Boolean = false, content: (Canvas) -> Unit = ::print): ByteArray {
        val bitmap = Bitmap().apply { allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)) }
        val canvas = Canvas(bitmap)
        canvas.clear(table)
        canvas.save()
        canvas.concat(matrixTo(sheet.corners.map { it.x * width to it.y * height }))
        content(canvas)
        canvas.restore()
        if (shadow) {
            val shades = Gradient.Colors(arrayOf(Color4f(0f, 0f, 0f, 0f), Color4f(0f, 0f, 0f, 0.56f)), null, FilterTileMode.CLAMP)
            val fall = Shader.makeLinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Gradient(shades))
            canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), Paint().apply { shader = fall })
        }
        if (noise) {
            // Small cameras add grain, and lamps are yellow.
            canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), Paint().apply { color = 0x18FFB040 })
            val info = bitmap.imageInfo
            val pixels = checkNotNull(bitmap.readPixels(info, info.minRowBytes))
            val random = Random(7)
            for (at in pixels.indices) if (at and 3 != 3) pixels[at] = ((pixels[at].toInt() and 255) + random.nextInt(-7, 8)).coerceIn(0, 255).toByte()
            bitmap.installPixels(info, pixels, info.minRowBytes)
        }
        return checkNotNull(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.JPEG, 92)).bytes
    }

    /** 210 by 297 units: a red bar on top, lines of text, and a blue box at the bottom right. */
    private fun print(canvas: Canvas) {
        fun box(left: Float, top: Float, width: Float, height: Float, color: Int) =
            canvas.drawRect(Rect.makeXYWH(left, top, width, height), Paint().apply { this.color = color; isAntiAlias = true })
        box(0f, 0f, 210f, 297f, Color.WHITE)
        box(20f, 20f, 120f, 14f, 0xFFC02020.toInt())
        for (line in 0 until 22) for (word in 0 until 6) box(20f + word * 28f, 50f + line * 8f, 22f - (line * 7 + word * 5) % 9, 3f, 0xFF202020.toInt())
        box(130f, 235f, 60f, 42f, 0xFF2040B0.toInt())
    }

    internal val regular by lazy { typeface("manrope_regular") }
    internal val bold by lazy { typeface("manrope_bold") }

    /** Letters are drawn in millimetres, so nothing may be rounded to whole ones. */
    internal fun font(typeface: Typeface, size: Float) = Font(typeface, size).apply {
        isSubpixel = true
        isLinearMetrics = true
        hinting = FontHinting.NONE
    }

    private fun typeface(name: String) =
        checkNotNull(FontMgr.default.makeFromFile("../../core/designsystem/src/commonMain/composeResources/font/$name.ttf"))

    private fun writeLetter(canvas: Canvas) {
        fun line(text: String, x: Float, y: Float, size: Float, color: Int = 0xFF1C1C1C.toInt(), heavy: Boolean = false) =
            canvas.drawString(text, x, y, font(if (heavy) bold else regular, size), Paint().apply { this.color = color; isAntiAlias = true })
        fun box(left: Float, top: Float, width: Float, height: Float, color: Int) =
            canvas.drawRect(Rect.makeXYWH(left, top, width, height), Paint().apply { this.color = color })
        box(0f, 0f, 210f, 297f, 0xFFF6F3EC.toInt())
        line("Harbour Street Library", 20f, 32f, 9f, 0xFF1F4E9E.toInt(), heavy = true)
        line("Reading room and archive", 20f, 39f, 4f, 0xFF5A5A5A.toInt())
        line("Thank you for lending us the photographs.", 20f, 58f, 4.6f, heavy = true)
        val text = listOf(
            "The album arrived safely and is kept in a dry, dark room. We have made",
            "a list of its forty-two pictures, with the names you gave us and the",
            "year of each one where we could find it. Two pictures show the old pier,",
            "which was taken down long before most of our readers were born.",
        )
        text.forEachIndexed { index, words -> line(words, 20f, 68f + index * 6.4f, 4.4f) }
        box(19f, 97f, 76f, 7f, 0xFFFFE94D.toInt())
        line("Please collect the album before spring.", 20f, 102f, 4.4f)
        line("Visitors sign the book at the desk. Bags stay in the lockers, and pens stay outside the reading room.", 20f, 112f, 3f)
        line("in pencil: ask about the second box", 22f, 128f, 6f, 0xFFB9B6B0.toInt())
        line("Paid", 158f, 128f, 11f, 0xFFC0282D.toInt(), heavy = true)
        drawLandscape(canvas, Rect.makeXYWH(20f, 140f, 170f, 96f))
        line("The pier at low tide. Drawn for this letter.", 20f, 243f, 3.2f, 0xFF5A5A5A.toInt())
        line("Ada Pierce, keeper of the archive", 20f, 262f, 4.4f)
        // Paper that was folded once.
        box(0f, 148.2f, 210f, 0.5f, 0x22000000)
    }

    private fun drawLandscape(canvas: Canvas, place: Rect) {
        fun part(top: Float, bottom: Float, from: Color4f, to: Color4f) {
            val shades = Gradient(Gradient.Colors(arrayOf(from, to), null, FilterTileMode.CLAMP))
            val upper = place.top + place.height * top
            val lower = place.top + place.height * bottom
            canvas.drawRect(Rect.makeLTRB(place.left, upper, place.right, lower), Paint().apply { shader = Shader.makeLinearGradient(0f, upper, 0f, lower, shades) })
        }
        part(0f, 0.55f, Color4f(0.18f, 0.36f, 0.62f), Color4f(0.93f, 0.72f, 0.5f))
        part(0.55f, 0.8f, Color4f(0.2f, 0.42f, 0.5f), Color4f(0.1f, 0.22f, 0.32f))
        part(0.8f, 1f, Color4f(0.45f, 0.36f, 0.22f), Color4f(0.25f, 0.18f, 0.1f))
        canvas.drawCircle(place.left + place.width * 0.72f, place.top + place.height * 0.3f, place.width * 0.06f, Paint().apply { color = 0xFFFFE3A8.toInt(); isAntiAlias = true })
        for (post in 0 until 9) {
            val x = place.left + place.width * (0.1f + post * 0.06f)
            canvas.drawRect(Rect.makeXYWH(x, place.top + place.height * 0.48f, place.width * 0.012f, place.height * 0.26f), Paint().apply { color = 0xFF2A1D14.toInt() })
        }
        canvas.drawRect(Rect.makeXYWH(place.left + place.width * 0.08f, place.top + place.height * 0.46f, place.width * 0.54f, place.height * 0.035f), Paint().apply { color = 0xFF3A281B.toInt() })
    }

    /** From the 210 by 297 sheet to four [points], by solving the eight equations they give. */
    internal fun matrixTo(points: List<Pair<Float, Float>>): Matrix33 {
        val from = listOf(0.0 to 0.0, 210.0 to 0.0, 210.0 to 297.0, 0.0 to 297.0)
        val rows = from.zip(points).flatMap { (at, to) ->
            val (x, y) = at
            val u = to.first.toDouble()
            val v = to.second.toDouble()
            listOf(
                doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u),
                doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v),
            )
        }.toTypedArray()
        for (column in 0 until 8) {
            val pivot = (column until 8).maxBy { abs(rows[it][column]) }
            rows[column] = rows[pivot].also { rows[pivot] = rows[column] }
            for (row in 0 until 8) if (row != column) {
                val factor = rows[row][column] / rows[column][column]
                for (at in column..8) rows[row][at] -= factor * rows[column][at]
            }
        }
        val solved = FloatArray(8) { (rows[it][8] / rows[it][it]).toFloat() }
        return Matrix33(solved[0], solved[1], solved[2], solved[3], solved[4], solved[5], solved[6], solved[7], 1f)
    }

    fun save(name: String, image: RasterImage) {
        val info = ImageInfo(image.width, image.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
        val png = Image.makeRaster(info, image.rgba, image.width * 4).encodeToData(EncodedImageFormat.PNG)
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").writeBytes(checkNotNull(png).bytes)
    }
}

internal fun RasterImage.at(x: Float, y: Float): List<Int> {
    val from = ((y * height).toInt() * width + (x * width).toInt()) * 4
    return List(3) { rgba[from + it].toInt() and 255 }
}
