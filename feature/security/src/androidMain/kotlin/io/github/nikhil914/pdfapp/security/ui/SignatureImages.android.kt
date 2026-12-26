package io.github.nikhil914.pdfapp.security.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.nikhil914.pdfapp.domain.SignatureArt

internal actual fun decodeImage(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val options = BitmapFactory.Options()
    // A full-size camera photo would take fifty megabytes.
    while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > MAX_SIDE) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

internal actual fun SignatureArt.Picture.toImageBitmap(): ImageBitmap {
    val colors = IntArray(width * height) { index ->
        fun part(offset: Int) = rgba[index * 4 + offset].toInt() and 255
        part(3) shl 24 or (part(0) shl 16) or (part(1) shl 8) or part(2)
    }
    return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val MAX_SIDE = 2_400
