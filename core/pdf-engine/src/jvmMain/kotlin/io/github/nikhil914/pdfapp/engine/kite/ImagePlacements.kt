package io.github.nikhil914.pdfapp.engine.kite

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.content.ContentStreamParser
import io.github.yuroyami.kitepdf.core.KiteRawApi
import io.github.yuroyami.kitepdf.core.filters.FilterChain
import io.github.yuroyami.kitepdf.core.parser.PdfArray
import io.github.yuroyami.kitepdf.core.parser.PdfDictionary
import io.github.yuroyami.kitepdf.core.parser.PdfInt
import io.github.yuroyami.kitepdf.core.parser.PdfName
import io.github.yuroyami.kitepdf.core.parser.PdfObject
import io.github.yuroyami.kitepdf.core.parser.PdfReal
import io.github.yuroyami.kitepdf.core.parser.PdfReference
import io.github.yuroyami.kitepdf.core.parser.PdfStream
import kotlin.math.hypot

/** The largest size, in points, at which page content draws each image, by object number. */
@OptIn(KiteRawApi::class)
internal class ImagePlacements(private val document: PdfDocument) {
    class Size(val width: Double, val height: Double)

    private val sizes = HashMap<Long, Size>()

    operator fun get(image: PdfReference): Size? = sizes[image.objectNumber]

    init {
        for (page in document.pages) visit(page.contentBytes, page.resources, Matrix.Identity, 0)
    }

    private fun visit(content: ByteArray, resources: PdfDictionary?, start: Matrix, depth: Int) {
        val objects = document.read(resources?.get("XObject")) as? PdfDictionary ?: return
        var matrix = start
        val saved = ArrayDeque<Matrix>()
        for (operation in runCatching { ContentStreamParser.parse(content) }.getOrDefault(emptyList())) {
            when (operation.operator) {
                "q" -> saved.addLast(matrix)
                "Q" -> matrix = saved.removeLastOrNull() ?: matrix
                "cm" -> Matrix.of(operation.operands)?.let { matrix = it * matrix }
                "Do" -> {
                    val reference = objects[(operation.operands.lastOrNull() as? PdfName)?.value] as? PdfReference ?: continue
                    val stream = document.read(reference) as? PdfStream ?: continue
                    when (stream.dict.getName("Subtype")) {
                        "Image" -> record(reference, matrix)
                        "Form" -> if (depth < MAX_DEPTH) {
                            val own = Matrix.of(document.read(stream.dict["Matrix"]) as? PdfArray ?: emptyList()) ?: Matrix.Identity
                            val inner = document.read(stream.dict["Resources"]) as? PdfDictionary ?: resources
                            val decoded = runCatching { FilterChain.decode(stream) }.getOrNull() ?: continue
                            visit(decoded, inner, own * matrix, depth + 1)
                        }
                    }
                }
            }
        }
    }

    private fun record(image: PdfReference, matrix: Matrix) {
        val known = sizes[image.objectNumber]
        val width = hypot(matrix.a, matrix.b)
        val height = hypot(matrix.c, matrix.d)
        sizes[image.objectNumber] = Size(maxOf(width, known?.width ?: 0.0), maxOf(height, known?.height ?: 0.0))
    }

    private class Matrix(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
        operator fun times(next: Matrix) = Matrix(
            a * next.a + b * next.c,
            a * next.b + b * next.d,
            c * next.a + d * next.c,
            c * next.b + d * next.d,
            e * next.a + f * next.c + next.e,
            e * next.b + f * next.d + next.f,
        )

        companion object {
            val Identity = Matrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

            fun of(values: List<PdfObject>): Matrix? {
                val n = values.mapNotNull { (it as? PdfReal)?.value ?: (it as? PdfInt)?.value?.toDouble() }
                return if (n.size == 6) Matrix(n[0], n[1], n[2], n[3], n[4], n[5]) else null
            }
        }
    }

    private companion object {
        const val MAX_DEPTH = 8
    }
}
