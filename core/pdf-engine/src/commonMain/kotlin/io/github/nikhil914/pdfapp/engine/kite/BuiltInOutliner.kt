package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.PathStep
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.engine.GlyphOutliner
import io.github.yuroyami.kitepdf.core.render.KitePath

/** Latin, Greek and Cyrillic letters in the app's own font, for platforms whose fonts are out of reach. */
class BuiltInOutliner : GlyphOutliner {
    private var regular: MarkFont? = null
    private var bold: MarkFont? = null

    override suspend fun prepare() {
        regular = MarkFont.of(false)
        bold = MarkFont.of(true)
    }

    override fun outline(text: String, size: Float, bold: Boolean): List<PathStep> {
        val font = checkNotNull(if (bold) this.bold else regular) { "the fonts are not loaded" }
        val scale = size / font.metrics.unitsPerEm
        var left = 0f
        return buildList {
            for (code in codePoints(text)) {
                val glyph = font.metrics.glyphIdForCodePoint(if (font.canDraw(code)) code else '?'.code)
                fun point(x: Double, y: Double) = PdfPoint(left + x.toFloat() * scale, y.toFloat() * scale)
                var last = 0.0 to 0.0
                for (segment in font.metrics.outlinePath(glyph)?.segments.orEmpty()) {
                    when (segment) {
                        is KitePath.Segment.MoveTo -> {
                            add(PathStep.Move(point(segment.x, segment.y)))
                            last = segment.x to segment.y
                        }
                        is KitePath.Segment.LineTo -> {
                            add(PathStep.Line(point(segment.x, segment.y)))
                            last = segment.x to segment.y
                        }
                        is KitePath.Segment.CurveTo -> {
                            add(PathStep.Curve(point(segment.x1, segment.y1), point(segment.x2, segment.y2), point(segment.x3, segment.y3)))
                            last = segment.x3 to segment.y3
                        }
                        is KitePath.Segment.QuadTo -> {
                            // PDF has only cubic curves.
                            fun towards(end: Double, control: Double) = end + (control - end) * 2 / 3
                            add(
                                PathStep.Curve(
                                    point(towards(last.first, segment.x1), towards(last.second, segment.y1)),
                                    point(towards(segment.x2, segment.x1), towards(segment.y2, segment.y1)),
                                    point(segment.x2, segment.y2),
                                ),
                            )
                            last = segment.x2 to segment.y2
                        }
                        KitePath.Segment.Close -> add(PathStep.Close)
                    }
                }
                left += font.metrics.advanceWidth(glyph) * scale
            }
        }
    }
}
