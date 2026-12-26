package io.github.nikhil914.pdfapp.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.nikhil914.pdfapp.engine.RasterImage
import java.io.ByteArrayOutputStream

actual fun RasterImage.toJpeg(): ByteArray {
    val file = ByteArrayOutputStream()
    check(toImageBitmap().asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, QUALITY, file)) { "The picture could not be packed." }
    return file.toByteArray()
}

actual fun imageFromJpeg(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

private const val QUALITY = 82
