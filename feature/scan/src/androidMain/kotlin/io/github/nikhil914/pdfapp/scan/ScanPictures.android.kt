package io.github.nikhil914.pdfapp.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import io.github.nikhil914.pdfapp.engine.RasterImage
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal actual fun decodePhoto(bytes: ByteArray, maxSide: Int): RasterImage? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val longSide = max(options.outWidth, options.outHeight)
    if (longSide <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (longSide / (options.inSampleSize * 2) >= maxSide) options.inSampleSize *= 2
    return try {
        val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val upright = photo.upright(orientation(bytes), min(1f, maxSide.toFloat() / max(photo.width, photo.height)))
        photo.recycle()
        val pixels = ByteBuffer.allocate(upright.byteCount)
        upright.copyPixelsToBuffer(pixels)
        RasterImage(upright.width, upright.height, pixels.array()).also { upright.recycle() }
    } catch (_: OutOfMemoryError) {
        null
    }
}

private fun orientation(bytes: ByteArray): Int = try {
    ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
} catch (_: IOException) {
    ExifInterface.ORIENTATION_NORMAL
}

/** Cameras store photos lying on their side and only note how to hold them. */
private fun Bitmap.upright(orientation: Int, scale: Float): Bitmap {
    val (degrees, mirrored) = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 270f to true
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
        ExifInterface.ORIENTATION_TRANSVERSE -> 90f to true
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
        else -> 0f to false
    }
    val sideways = degrees == 90f || degrees == 270f
    val newWidth = ((if (sideways) height else width) * scale).roundToInt().coerceAtLeast(1)
    val newHeight = ((if (sideways) width else height) * scale).roundToInt().coerceAtLeast(1)
    val matrix = Matrix().apply {
        postTranslate(-width / 2f, -height / 2f)
        if (mirrored) postScale(-1f, 1f)
        postRotate(degrees)
        postScale(scale, scale)
        postTranslate(newWidth / 2f, newHeight / 2f)
    }
    val upright = Bitmap.createBitmap(newWidth, newHeight, Bitmap.Config.ARGB_8888)
    // Paper shows through where a picture is transparent.
    upright.eraseColor(Color.WHITE)
    Canvas(upright).drawBitmap(this, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    return upright
}
