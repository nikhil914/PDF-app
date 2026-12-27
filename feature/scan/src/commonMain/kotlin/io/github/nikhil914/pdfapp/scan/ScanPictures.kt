package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.engine.RasterImage

/**
 * Reads a photo, turned the way it was taken and with neither side longer than [maxSide]. Null when
 * this device cannot read it.
 */
internal expect fun decodePhoto(bytes: ByteArray, maxSide: Int): RasterImage?
