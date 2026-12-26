package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.nikhil914.pdfapp.engine.RasterImage
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

actual fun RasterImage.toJpeg(): ByteArray {
    val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
    val data = Image.makeRaster(info, rgba, width * 4).encodeToData(EncodedImageFormat.JPEG, QUALITY)
    return checkNotNull(data) { "The picture could not be packed." }.bytes
}

actual fun imageFromJpeg(bytes: ByteArray): ImageBitmap? = try {
    Image.makeFromEncoded(bytes).toComposeImageBitmap()
} catch (_: IllegalArgumentException) {
    null
}

private const val QUALITY = 82
