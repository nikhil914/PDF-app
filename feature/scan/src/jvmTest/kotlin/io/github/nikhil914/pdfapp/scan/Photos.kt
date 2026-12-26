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
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import java.io.File
import kotlin.math.abs

/** Photos of a printed A4 sheet on a table, made without a camera. */
internal object Photos {
    /** Where a sheet lies that is seen at an angle. */
    val Tilted = Quad(Corner(0.20f, 0.06f), Corner(0.78f, 0.09f), Corner(0.88f, 0.93f), Corner(0.08f, 0.90f))

    fun jpeg(sheet: Quad = Tilted, width: Int = 1200, height: Int = 1600, shadow: Boolean = true, table: Int = 0xFF5B4636.toInt()): ByteArray {
        val bitmap = Bitmap().apply { allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)) }
        val canvas = Canvas(bitmap)
        canvas.clear(table)
        canvas.save()
        canvas.concat(matrixTo(sheet.corners.map { it.x * width to it.y * height }))
        print(canvas)
        canvas.restore()
        if (shadow) {
            val shades = Gradient.Colors(arrayOf(Color4f(0f, 0f, 0f, 0f), Color4f(0f, 0f, 0f, 0.56f)), null, FilterTileMode.CLAMP)
            val fall = Shader.makeLinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Gradient(shades))
            canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), Paint().apply { shader = fall })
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

    /** From the 210 by 297 sheet to four [points], by solving the eight equations they give. */
    private fun matrixTo(points: List<Pair<Float, Float>>): Matrix33 {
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
