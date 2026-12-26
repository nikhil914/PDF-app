package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.InkPoint
import io.github.nikhil914.pdfapp.domain.PageRotation
import io.github.nikhil914.pdfapp.domain.SignatureArt
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs

/** Writes signature art as page content in a box of [width] by [height], upright on a page turned by [turn]. */
internal class SignatureDrawing(width: Double, height: Double, private val turn: PageRotation) {
    /** The box as the reader sees it. */
    val shownWidth = if (turn.swapsAxes) height else width
    val shownHeight = if (turn.swapsAxes) width else height

    val upright: String = when (turn) {
        PageRotation.None -> ""
        PageRotation.Clockwise90 -> "0 1 -1 0 ${n(width)} 0 cm\n"
        PageRotation.Half -> "-1 0 0 -1 ${n(width)} ${n(height)} cm\n"
        PageRotation.Clockwise270 -> "0 -1 1 0 0 ${n(height)} cm\n"
    }

    /** [art] centred in the left [share] of the box. */
    fun art(art: SignatureArt, share: Double = 1.0): String {
        val room = shownWidth * share
        val fitted = minOf(room, shownHeight * art.aspectRatio)
        val scaledHeight = fitted / art.aspectRatio
        return buildString {
            append("q\n").append(upright)
            append("1 0 0 1 ${n((room - fitted) / 2)} ${n((shownHeight - scaledHeight) / 2)} cm\n")
            when (art) {
                is SignatureArt.Ink -> ink(art, fitted / art.width)
                is SignatureArt.Picture -> {
                    append("${n(fitted)} 0 0 ${n(scaledHeight)} 0 0 cm\n")
                    picture(art)
                }
            }
            append("Q\n")
        }
    }

    private fun StringBuilder.ink(art: SignatureArt.Ink, scale: Double) {
        append("${n(scale)} 0 0 ${n(-scale)} 0 ${n(art.height * scale)} cm\n1 J 1 j\n")
        append(color(art.color shr 16, art.color shr 8, art.color)).append(" RG\n")
        for (stroke in art.strokes) {
            val points = stroke.ifEmpty { continue }
            if (points.size == 1) {
                val dot = points[0]
                append("${n(art.penWidth * (0.5 + dot.pressure))} w ${n(dot.x)} ${n(dot.y)} m ${n(dot.x)} ${n(dot.y)} l S\n")
                continue
            }
            var from = points.first()
            for (index in 1 until points.size) {
                val control = points[index - 1]
                val to = if (index == points.lastIndex) points[index] else middle(points[index - 1], points[index])
                segment(art, from, if (index == points.lastIndex) middle(from, to) else control, to, to.pressure)
                from = to
            }
        }
    }

    /** A quadratic curve; PDF has cubic ones only. */
    private fun StringBuilder.segment(art: SignatureArt.Ink, from: InkPoint, control: InkPoint, to: InkPoint, pressure: Float) {
        fun third(a: Float, b: Float) = n(a + (b - a) * 2.0 / 3)
        append("${n(art.penWidth * (0.5 + pressure))} w ${n(from.x)} ${n(from.y)} m ")
        append("${third(from.x, control.x)} ${third(from.y, control.y)} ${third(to.x, control.x)} ${third(to.y, control.y)} ")
        append("${n(to.x)} ${n(to.y)} c S\n")
    }

    private fun middle(a: InkPoint, b: InkPoint) = InkPoint((a.x + b.x) / 2, (a.y + b.y) / 2, (a.pressure + b.pressure) / 2)

    /** Inline images have no soft mask, so ink on nothing becomes a stencil and anything else sits on white. */
    private fun StringBuilder.picture(source: SignatureArt.Picture) {
        val ink = inkColor(source)
        val art = reduced(source, if (ink != null) MAX_STENCIL else MAX_COLOR)
        val data: ByteArray
        if (ink != null) {
            append(color(ink[0], ink[1], ink[2])).append(" rg\n")
            append("BI /W ${art.width} /H ${art.height} /IM true /BPC 1")
            val stride = (art.width + 7) / 8
            data = ByteArray(stride * art.height) { 0xFF.toByte() }
            for (y in 0 until art.height) for (x in 0 until art.width) {
                if (art.channel(y * art.width + x, 3) < 128) continue
                val at = y * stride + x / 8
                data[at] = (data[at].toInt() and (0x80 shr (x % 8)).inv()).toByte()
            }
        } else {
            append("BI /W ${art.width} /H ${art.height} /CS /RGB /BPC 8")
            data = ByteArray(art.width * art.height * 3)
            for (index in 0 until art.width * art.height) {
                val alpha = art.channel(index, 3)
                for (channel in 0 until 3) {
                    data[index * 3 + channel] = ((art.channel(index, channel) * alpha + 255 * (255 - alpha)) / 255).toByte()
                }
            }
        }
        append(" /F [/A85 /Fl]\nID ").append(ascii85(deflate(data))).append("\nEI\n")
    }

    /** The one colour of a picture that is ink on nothing, or null for any other picture. */
    private fun inkColor(art: SignatureArt.Picture): IntArray? {
        val count = art.width * art.height
        val visible = (0 until count).filter { art.channel(it, 3) >= 128 }
        if (visible.isEmpty() || visible.size > count * 9 / 10) return null
        val mean = IntArray(3) { channel -> (visible.sumOf { art.channel(it, channel).toLong() } / visible.size).toInt() }
        val apart = visible.count { index -> (0 until 3).any { abs(art.channel(index, it) - mean[it]) > SAME_INK } }
        return mean.takeIf { apart <= visible.size / 10 }
    }

    private fun reduced(art: SignatureArt.Picture, limit: Int): SignatureArt.Picture {
        val step = (maxOf(art.width, art.height) + limit - 1) / limit
        if (step <= 1) return art
        val width = (art.width / step).coerceAtLeast(1)
        val height = (art.height / step).coerceAtLeast(1)
        val out = ByteArray(width * height * 4)
        for (y in 0 until height) for (x in 0 until width) {
            val sums = IntArray(4)
            var pixels = 0
            for (dy in 0 until step) for (dx in 0 until step) {
                val sourceX = x * step + dx
                val sourceY = y * step + dy
                if (sourceX >= art.width || sourceY >= art.height) continue
                for (channel in 0 until 4) sums[channel] += art.channel(sourceY * art.width + sourceX, channel)
                pixels++
            }
            for (channel in 0 until 4) out[(y * width + x) * 4 + channel] = (sums[channel] / pixels).toByte()
        }
        return SignatureArt.Picture(width, height, out)
    }

    private fun SignatureArt.Picture.channel(index: Int, channel: Int) = rgba[index * 4 + channel].toInt() and 0xFF

    private fun color(red: Int, green: Int, blue: Int) = listOf(red, green, blue).joinToString(" ") { n((it and 0xFF) / 255.0) }

    private fun deflate(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(data) } }.toByteArray()

    private fun ascii85(data: ByteArray): String = buildString(data.size * 5 / 4 + 16) {
        var at = 0
        while (at < data.size) {
            val taken = minOf(4, data.size - at)
            var word = 0L
            for (index in 0 until 4) word = word shl 8 or if (index < taken) (data[at + index].toLong() and 0xFF) else 0L
            if (word == 0L && taken == 4) {
                append('z')
            } else {
                val digits = CharArray(5)
                for (index in 4 downTo 0) {
                    digits[index] = '!' + (word % 85).toInt()
                    word /= 85
                }
                append(digits, 0, taken + 1)
            }
            at += 4
            if (at % 72 == 0) append('\n')
        }
        append("~>")
    }

    private companion object {
        const val MAX_STENCIL = 1600
        const val MAX_COLOR = 1000
        const val SAME_INK = 64

        fun n(value: Number): String = String.format(Locale.ROOT, "%.4f", value.toDouble())
    }
}
