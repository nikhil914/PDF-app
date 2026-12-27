package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.engine.Compression
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.filters.FilterChain
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfBoolean
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfNull
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import io.github.yuroyami.kitepdf.core.render.KiteImageData
import io.github.yuroyami.kitepdf.core.render.KiteRaster
import io.github.yuroyami.kitepdf.core.render.encodeJpeg
import io.github.yuroyami.kitepdf.core.render.toShrunkRgbaBytes
import io.github.yuroyami.kitepdf.writer.PdfStreams

@OptIn(KiteRawApi::class)
internal class Compressor(private val document: PdfDocument, private val level: Compression) {
    private val editor = document.editor()

    fun write(): ByteArray {
        for (page in document.pages) {
            val entries = document.completePage(page)
            // Thumbnails and other programs' working copies of the page.
            if (entries.keys.removeAll(setOf("Thumb", "PieceInfo"))) editor.updateObject(page.requireReference(), PdfDictionary(entries))
        }
        val placements = if (level.imageDpi == null) null else ImagePlacements(document)
        for (reference in reachable()) {
            val stream = document.read(reference) as? PdfStream ?: continue
            val smaller = if (stream.dict.getName("Subtype") == "Image") {
                placements?.get(reference)?.let { smallerPicture(stream, it) }
            } else {
                smallerStream(stream)
            }
            if (smaller != null) editor.updateObject(reference, smaller)
        }
        return editor.saveRewritten(useObjectStreams = true)
    }

    private fun reachable(): Set<PdfReference> {
        val found = LinkedHashSet<PdfReference>()
        val waiting = ArrayDeque<PdfReference>()
        document.catalog.references { if (found.add(it)) waiting += it }
        while (waiting.isNotEmpty()) document.read(waiting.removeFirst()).references { if (found.add(it)) waiting += it }
        return found
    }

    private fun smallerStream(stream: PdfStream): PdfStream? {
        if (stream.dict.getName("Type") == "Metadata") return null
        val filter = document.read(stream.dict["Filter"])
        val filters = when (filter) {
            is PdfName -> listOf(filter.value)
            is PdfArray -> filter.map { (it as? PdfName)?.value.orEmpty() }
            else -> emptyList()
        }
        if (filters == listOf("FlateDecode") || filters.any { it in PICTURE_CODECS }) return null
        val data = runCatching { FilterChain.decode(stream) }.getOrNull() ?: return null
        val packed = PdfStreams.flate(data, stream.dict.map - setOf("Filter", "DecodeParms", "Length"))
        return packed.takeIf { it.rawBytes.size < stream.rawBytes.size }
    }

    private fun smallerPicture(stream: PdfStream, placed: ImagePlacements.Size): PdfStream? {
        val dictionary = stream.dict
        if (!canBecomeJpeg(dictionary)) return null
        val width = dictionary.getInt("Width")?.toInt() ?: return null
        val height = dictionary.getInt("Height")?.toInt() ?: return null
        val dpi = level.imageDpi ?: return null
        val shrink = minOf(width / (placed.width / 72 * dpi), height / (placed.height / 72 * dpi))
            .takeIf { it.isFinite() }?.toInt()?.coerceIn(1, MAX_SHRINK) ?: return null
        val bytes = stream.rawBytes
        // Another round of JPEG at full size would lose quality for next to nothing.
        if (shrink == 1 && dictionary.lastFilter() == "DCTDecode") return null

        val colors = PdfStream(PdfDictionary(dictionary.map - "SMask"), bytes)
        val rgba = runCatching { KiteImageData.from(colors, document).toShrunkRgbaBytes(shrink, shrink) }.getOrNull() ?: return null
        val newWidth = (width + shrink - 1) / shrink
        val newHeight = (height + shrink - 1) / shrink
        if (rgba.size != newWidth * newHeight * 4) return null
        val pixels = IntArray(newWidth * newHeight) { i ->
            val at = i * 4
            (0xFF shl 24) or (rgba[at].toInt() and 0xFF shl 16) or (rgba[at + 1].toInt() and 0xFF shl 8) or (rgba[at + 2].toInt() and 0xFF)
        }
        val jpeg = KiteRaster(newWidth, newHeight, pixels).encodeJpeg(level.jpegQuality)
        if (jpeg.size > bytes.size * WORTHWHILE) return null
        val entries = LinkedHashMap(dictionary.map - setOf("DecodeParms", "Decode", "Length", "Intent"))
        entries["Width"] = PdfInt(newWidth.toLong())
        entries["Height"] = PdfInt(newHeight.toLong())
        entries["ColorSpace"] = PdfName("DeviceRGB")
        entries["BitsPerComponent"] = PdfInt(8)
        entries["Filter"] = PdfName("DCTDecode")
        return PdfStream(PdfDictionary(entries), jpeg)
    }

    /** Leaves out drawings with few colours, print colours and masks, which JPEG would spoil. */
    private fun canBecomeJpeg(picture: PdfDictionary): Boolean {
        if ((picture["ImageMask"] as? PdfBoolean)?.value == true) return false
        if (picture.getInt("BitsPerComponent") != 8L || picture["Mask"] != null) return false
        val mask = document.read(picture["SMask"])
        if (mask != PdfNull && (mask as? PdfStream)?.dict?.containsKey("Matte") != false) return false
        val space = document.read(picture["ColorSpace"])
        return when {
            space is PdfName -> space.value in setOf("DeviceRGB", "DeviceGray")
            space !is PdfArray -> false
            (space.firstOrNull() as? PdfName)?.value in setOf("CalRGB", "CalGray") -> true
            (space.firstOrNull() as? PdfName)?.value == "ICCBased" ->
                (document.read(space.getOrNull(1)) as? PdfStream)?.dict?.getInt("N") in setOf(1L, 3L)
            else -> false
        }
    }

    private fun PdfDictionary.lastFilter(): String? = when (val filter = document.read(this["Filter"])) {
        is PdfName -> filter.value
        is PdfArray -> (filter.lastOrNull() as? PdfName)?.value
        else -> null
    }

    private companion object {
        const val MAX_SHRINK = 64
        const val WORTHWHILE = 0.9
        val PICTURE_CODECS = setOf("DCTDecode", "JPXDecode", "JBIG2Decode", "CCITTFaxDecode")
    }
}
