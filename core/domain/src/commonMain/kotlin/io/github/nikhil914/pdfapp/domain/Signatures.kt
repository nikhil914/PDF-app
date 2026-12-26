package io.github.nikhil914.pdfapp.domain

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/** A quadratic curve of a pen stroke. */
class InkCurve(val from: InkPoint, val control: InkPoint, val to: InkPoint, val width: Float)

/** What a signature looks like. The origin is top-left. */
sealed interface SignatureArt {
    val aspectRatio: Float

    /** Pen strokes in a box of [width] by [height]. */
    @Serializable
    data class Ink(
        val strokes: List<List<InkPoint>>,
        val width: Float,
        val height: Float,
        val penWidth: Float,
        val color: Int,
    ) : SignatureArt {
        override val aspectRatio: Float get() = width / height

        /** The strokes as smooth curves, each with its own line width. A dot starts and ends in one place. */
        fun curves(): List<InkCurve> = strokes.flatMap { points ->
            if (points.isEmpty()) return@flatMap emptyList()
            var from = points.first()
            if (points.size == 1) return@flatMap listOf(InkCurve(from, from, from, widthAt(from)))
            (1..points.lastIndex).map { index ->
                val last = index == points.lastIndex
                val to = if (last) points[index] else middle(points[index - 1], points[index])
                InkCurve(from, if (last) middle(from, to) else points[index - 1], to, widthAt(to)).also { from = to }
            }
        }

        private fun widthAt(point: InkPoint) = penWidth * (0.5f + point.pressure)

        private fun middle(a: InkPoint, b: InkPoint) =
            InkPoint((a.x + b.x) / 2, (a.y + b.y) / 2, (a.pressure + b.pressure) / 2)

        /** Cuts the box down to the strokes, so an empty margin does not shrink the signature. */
        fun trimmed(): Ink? {
            val points = strokes.flatten()
            if (points.isEmpty()) return null
            val margin = penWidth
            val left = points.minOf { it.x } - margin
            val top = points.minOf { it.y } - margin
            return copy(
                strokes = strokes.map { stroke -> stroke.map { it.copy(x = it.x - left, y = it.y - top) } },
                width = points.maxOf { it.x } + margin - left,
                height = points.maxOf { it.y } + margin - top,
            )
        }
    }

    /** A picture, four bytes each in R, G, B, A order, rows packed. */
    class Picture(val width: Int, val height: Int, val rgba: ByteArray) : SignatureArt {
        init {
            require(width > 0 && height > 0 && rgba.size == width * height * 4) { "not a ${width}x$height picture" }
        }

        override val aspectRatio: Float get() = width.toFloat() / height

        /** Turns a photo of ink on paper into ink on nothing, and cuts off the empty margin. */
        fun withoutPaper(): Picture? {
            val lightness = IntArray(width * height) { lightnessOf(it) }
            val sorted = lightness.copyOf().also { it.sort() }
            val paper = sorted[(sorted.size - 1) * 7 / 10]
            val ink = sorted[sorted.size / 200]
            if (paper - ink < MIN_CONTRAST) return null
            val out = rgba.copyOf()
            for (index in lightness.indices) {
                val darkness = (paper - lightness[index]).toFloat() / (paper - ink)
                // The lightest quarter is paper grain and shadow.
                val alpha = ((darkness - 0.25f) / 0.5f).coerceIn(0f, 1f)
                out[index * 4 + 3] = (alpha * 255).toInt().toByte()
            }
            return Picture(width, height, out).cropped()
        }

        fun cropped(): Picture? {
            var left = width
            var right = -1
            var top = height
            var bottom = -1
            for (y in 0 until height) for (x in 0 until width) {
                if (rgba[(y * width + x) * 4 + 3].toInt() and 0xFF < VISIBLE) continue
                left = min(left, x)
                right = max(right, x)
                top = min(top, y)
                bottom = max(bottom, y)
            }
            if (right < left) return null
            val newWidth = right - left + 1
            val newHeight = bottom - top + 1
            val out = ByteArray(newWidth * newHeight * 4)
            for (row in 0 until newHeight) {
                val from = ((top + row) * width + left) * 4
                rgba.copyInto(out, row * newWidth * 4, from, from + newWidth * 4)
            }
            return Picture(newWidth, newHeight, out)
        }

        private fun lightnessOf(index: Int): Int {
            val at = index * 4
            val alpha = rgba[at + 3].toInt() and 0xFF
            val gray = ((rgba[at].toInt() and 0xFF) * 299 + (rgba[at + 1].toInt() and 0xFF) * 587 + (rgba[at + 2].toInt() and 0xFF) * 114) / 1000
            return (gray * alpha + 255 * (255 - alpha)) / 255
        }

        private companion object {
            const val MIN_CONTRAST = 40
            const val VISIBLE = 32
        }
    }
}

/** Where a signature goes: [rect] in page space, filled by [art] without stretching it. */
data class SignaturePlacement(val page: Int, val rect: PdfRect)

/** What is known about one digital signature in the document. */
data class SignatureReport(
    val fieldName: String,
    val state: State,
    /** The name in the certificate, or the name the file claims when there is no certificate. */
    val signer: String?,
    val issuer: String?,
    /** The issuer is one the user chose to trust. */
    val trusted: Boolean,
    val revoked: Boolean,
    /** The certificate was outside its validity period when the document was signed. */
    val expired: Boolean,
    val changes: Changes,
    /** The time the signer's own clock gave, as `yyyy-mm-dd hh:mm` with its offset. */
    val signedAt: String?,
    val reason: String?,
    val location: String?,
    /** The signer's certificate in DER, for the user to trust. */
    val certificate: ByteArray?,
) {
    enum class State { Intact, Broken, Unknown }

    /** What later versions of the file changed. */
    enum class Changes { None, Allowed, NotAllowed }
}

enum class SignatureVerdict {
    /** Every signature is intact and its signer is trusted. */
    Trusted,

    /** Every signature is intact, but who signed is not confirmed. */
    UnknownSigner,

    /** Something in a signature cannot be checked. */
    Uncertain,

    /** The document changed after signing in a way the signature does not allow, or a certificate was revoked. */
    Invalid,
    ;

    companion object {
        /** The worst case over all signatures; null when there are none. */
        fun of(reports: List<SignatureReport>): SignatureVerdict? = reports.maxOfOrNull { report ->
            when {
                report.state == SignatureReport.State.Broken || report.revoked -> Invalid
                report.changes == SignatureReport.Changes.NotAllowed -> Invalid
                report.state == SignatureReport.State.Unknown || report.expired -> Uncertain
                report.trusted -> Trusted
                else -> UnknownSigner
            }
        }
    }
}
