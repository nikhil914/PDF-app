package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal actual fun decodePhoto(bytes: ByteArray, maxSide: Int): RasterImage? {
    val photo = try {
        Image.makeFromEncoded(bytes)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val scale = min(1f, maxSide.toFloat() / max(photo.width, photo.height))
    val info = ImageInfo(
        (photo.width * scale).roundToInt().coerceAtLeast(1),
        (photo.height * scale).roundToInt().coerceAtLeast(1),
        ColorType.RGBA_8888,
        ColorAlphaType.PREMUL,
    )
    val bitmap = Bitmap()
    try {
        bitmap.allocPixels(info)
        val canvas = Canvas(bitmap)
        // Paper shows through where a picture is transparent.
        canvas.clear(Color.WHITE)
        val whole = Rect.makeWH(info.width.toFloat(), info.height.toFloat())
        canvas.drawImageRect(photo, Rect.makeWH(photo.width.toFloat(), photo.height.toFloat()), whole, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
        canvas.close()
        return bitmap.readPixels(info, info.minRowBytes, 0, 0)?.let { RasterImage(info.width, info.height, it) }
    } finally {
        bitmap.close()
        photo.close()
    }
}
