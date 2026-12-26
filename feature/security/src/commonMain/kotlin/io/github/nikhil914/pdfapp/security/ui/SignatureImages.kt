package io.github.nikhil914.pdfapp.security.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.nikhil914.pdfapp.domain.SignatureArt
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Null when [bytes] are not a picture this device can read. */
internal expect fun decodeImage(bytes: ByteArray): ImageBitmap?

internal expect fun SignatureArt.Picture.toImageBitmap(): ImageBitmap

@Composable
internal fun rememberSignatureImage(art: SignatureArt): ImageBitmap? =
    remember(art) { (art as? SignatureArt.Picture)?.toImageBitmap() }

/** Draws [art] as large as [area] allows, in its middle. [image] comes from [rememberSignatureImage]. */
internal fun DrawScope.drawSignature(art: SignatureArt, image: ImageBitmap?, area: Size = size) {
    val wide = min(area.width, area.height * art.aspectRatio)
    val tall = wide / art.aspectRatio
    val corner = Offset((area.width - wide) / 2, (area.height - tall) / 2)
    when (art) {
        is SignatureArt.Ink -> withTransform({
            translate(corner.x, corner.y)
            scale(wide / art.width, wide / art.width, Offset.Zero)
        }) { drawInk(art) }
        is SignatureArt.Picture -> if (image != null) {
            withTransform({ translate(corner.x, corner.y) }) {
                drawImage(
                    image,
                    dstSize = IntSize(wide.roundToInt().coerceAtLeast(1), tall.roundToInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}

internal fun DrawScope.drawInk(art: SignatureArt.Ink) {
    val color = Color(art.color or OPAQUE)
    for (curve in art.curves()) {
        if (curve.from == curve.to) {
            drawCircle(color, curve.width / 2, Offset(curve.from.x, curve.from.y))
            continue
        }
        val path = Path().apply {
            moveTo(curve.from.x, curve.from.y)
            quadraticTo(curve.control.x, curve.control.y, curve.to.x, curve.to.y)
        }
        drawPath(path, color, style = Stroke(curve.width, cap = StrokeCap.Round))
    }
}

/** Reads the pixels, averaging neighbours so that neither side is longer than [limit]. */
internal fun ImageBitmap.toPicture(limit: Int): SignatureArt.Picture {
    val pixels = IntArray(width * height)
    readPixels(pixels)
    val step = max(1, ceil(max(width, height) / limit.toFloat()).toInt())
    val newWidth = max(1, width / step)
    val newHeight = max(1, height / step)
    val out = ByteArray(newWidth * newHeight * 4)
    for (y in 0 until newHeight) for (x in 0 until newWidth) {
        var alpha = 0
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        for (sourceY in y * step until min(height, (y + 1) * step)) for (sourceX in x * step until min(width, (x + 1) * step)) {
            val pixel = pixels[sourceY * width + sourceX]
            val a = pixel ushr 24
            alpha += a
            red += (pixel shr 16 and 255) * a
            green += (pixel shr 8 and 255) * a
            blue += (pixel and 255) * a
            count++
        }
        val at = (y * newWidth + x) * 4
        if (alpha > 0) {
            out[at] = (red / alpha).toByte()
            out[at + 1] = (green / alpha).toByte()
            out[at + 2] = (blue / alpha).toByte()
        }
        out[at + 3] = (alpha / count).toByte()
    }
    return SignatureArt.Picture(newWidth, newHeight, out)
}

/** A quarter turn clockwise. */
internal fun SignatureArt.Picture.turned(): SignatureArt.Picture {
    val out = ByteArray(rgba.size)
    for (y in 0 until height) for (x in 0 until width) {
        val from = (y * width + x) * 4
        rgba.copyInto(out, (x * height + height - 1 - y) * 4, from, from + 4)
    }
    return SignatureArt.Picture(height, width, out)
}

/** Draws [text] once and keeps the result, so it looks the same wherever the document is opened. */
internal fun TextMeasurer.signature(text: String, style: TextStyle, color: Int): SignatureArt.Picture? {
    if (text.isBlank()) return null
    val density = Density(1f)
    val layout = measure(
        text.trim(),
        style.copy(color = Color(color or OPAQUE), fontSize = TEXT_SIZE.sp),
        softWrap = false,
        maxLines = 1,
        layoutDirection = LayoutDirection.Ltr,
        density = density,
    )
    // Slanted letters reach beyond the measured box.
    val width = layout.size.width + 2 * TEXT_MARGIN
    val height = layout.size.height + 2 * TEXT_MARGIN
    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawText(layout, topLeft = Offset(TEXT_MARGIN.toFloat(), TEXT_MARGIN.toFloat()))
    }
    return bitmap.toPicture(PICTURE_LIMIT).cropped()
}

/** Longest side of a stored signature in pixels, sharp enough for print at the size of a signature. */
internal const val PICTURE_LIMIT = 900
private const val TEXT_SIZE = 140
private const val TEXT_MARGIN = 60
private const val OPAQUE = 0xFF shl 24
