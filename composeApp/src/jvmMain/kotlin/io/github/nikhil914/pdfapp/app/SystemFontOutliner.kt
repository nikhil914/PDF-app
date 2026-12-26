package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.domain.PathStep
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.engine.GlyphOutliner
import java.awt.Font
import java.awt.font.FontRenderContext
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.PathIterator

/** Letters as this computer's fonts draw them. Java looks for another font when one lacks a letter. */
internal object SystemFontOutliner : GlyphOutliner {
    override fun outline(text: String, size: Float, bold: Boolean): List<PathStep> {
        if (text.isBlank()) return emptyList()
        val font = Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size)
        val upwards = AffineTransform.getScaleInstance(1.0, -1.0)
        val outline = TextLayout(text, font, FontRenderContext(null, true, true)).getOutline(upwards)
        val steps = ArrayList<PathStep>()
        val at = FloatArray(6)
        var last = PdfPoint(0f, 0f)
        val path = outline.getPathIterator(null)
        while (!path.isDone) {
            val kind = path.currentSegment(at)
            when (kind) {
                PathIterator.SEG_MOVETO -> steps += PathStep.Move(PdfPoint(at[0], at[1]))
                PathIterator.SEG_LINETO -> steps += PathStep.Line(PdfPoint(at[0], at[1]))
                PathIterator.SEG_QUADTO -> {
                    // PDF has only cubic curves.
                    val control = PdfPoint(at[0], at[1])
                    val end = PdfPoint(at[2], at[3])
                    steps += PathStep.Curve(towards(last, control), towards(end, control), end)
                }
                PathIterator.SEG_CUBICTO ->
                    steps += PathStep.Curve(PdfPoint(at[0], at[1]), PdfPoint(at[2], at[3]), PdfPoint(at[4], at[5]))
                PathIterator.SEG_CLOSE -> steps += PathStep.Close
            }
            when (kind) {
                PathIterator.SEG_MOVETO, PathIterator.SEG_LINETO -> last = PdfPoint(at[0], at[1])
                PathIterator.SEG_QUADTO -> last = PdfPoint(at[2], at[3])
                PathIterator.SEG_CUBICTO -> last = PdfPoint(at[4], at[5])
            }
            path.next()
        }
        return steps
    }

    private fun towards(end: PdfPoint, control: PdfPoint) =
        PdfPoint(end.x + (control.x - end.x) * 2 / 3, end.y + (control.y - end.y) * 2 / 3)
}
