package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.PageEditException
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.render.KiteImageData
import io.github.yuroyami.kitepdf.core.render.toRgbaBytes
import io.github.yuroyami.kitepdf.core.render.toShrunkRgbaBytes
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import io.github.yuroyami.kitepdf.writer.PdfImage

internal class Picture(val image: PdfImage, val width: Int, val height: Int)

/** A JPEG that is already upright goes in as it is; anything else is decoded and stored without loss. */
internal fun readPicture(bytes: ByteArray): Picture {
    val image = runCatching { KiteImageData.fromEncodedImage(bytes) }.getOrNull() ?: throw unknownImage()
    // The decoder keeps the file only when nothing has to be turned.
    if (bytes.isJpeg() && image.encodedBytes === bytes) {
        runCatching { PdfImage.jpeg(bytes) }.getOrNull()?.let { return Picture(it, image.width, image.height) }
    }
    val shrink = shrinkToLimit(image.width, image.height)
    val rgba = (if (shrink == 1) image.toRgbaBytes() else image.toShrunkRgbaBytes(shrink, shrink)) ?: throw unknownImage()
    val width = (image.width + shrink - 1) / shrink
    val height = (image.height + shrink - 1) / shrink
    return Picture(PdfImage.rgba(rgba, width, height), width, height)
}

internal fun pictureSize(bytes: ByteArray): PdfPageSize? =
    runCatching { KiteImageData.fromEncodedImage(bytes) }.getOrNull()?.let { PdfPageSize(it.width.toFloat(), it.height.toFloat()) }

/** A one-page document that shows the picture as large as fits. */
internal fun picturePage(bytes: ByteArray, size: PdfPageSize): PdfDocument {
    val picture = readPicture(bytes)
    val box = fitInside(picture.width.toFloat(), picture.height.toFloat(), ViewRect(0f, 0f, size.width, size.height))
    val built = PdfBuilder().page(size.width.toDouble(), size.height.toDouble()) {
        drawImage(picture.image, box.left.toDouble(), (size.height - box.bottom).toDouble(), box.width.toDouble(), box.height.toDouble())
    }.build()
    return PdfDocument.open(built)
}

internal fun fitInside(width: Float, height: Float, box: ViewRect): ViewRect {
    val scale = minOf(box.width / width, box.height / height)
    val left = box.left + (box.width - width * scale) / 2
    val top = box.top + (box.height - height * scale) / 2
    return ViewRect(left, top, left + width * scale, top + height * scale)
}

private fun ByteArray.isJpeg() = size > 2 && this[0] == 0xFF.toByte() && this[1] == 0xD8.toByte()

private fun unknownImage() = PageEditException(PageEditException.Reason.UnknownImage)

private fun shrinkToLimit(width: Int, height: Int): Int {
    var shrink = 1
    while (width.toLong() / shrink * (height / shrink) > MAX_PIXELS) shrink++
    return shrink
}

/** Decoding needs four bytes for each pixel. */
private const val MAX_PIXELS = 36_000_000L
