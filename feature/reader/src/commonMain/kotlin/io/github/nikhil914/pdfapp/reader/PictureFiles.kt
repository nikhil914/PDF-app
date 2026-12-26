package io.github.nikhil914.pdfapp.reader

import androidx.compose.ui.graphics.ImageBitmap
import io.github.nikhil914.pdfapp.engine.RasterImage

/** The picture as a small JPEG file, for keeping. */
expect fun RasterImage.toJpeg(): ByteArray

/** Reads a file made by [toJpeg]; null when it is damaged. */
expect fun imageFromJpeg(bytes: ByteArray): ImageBitmap?
