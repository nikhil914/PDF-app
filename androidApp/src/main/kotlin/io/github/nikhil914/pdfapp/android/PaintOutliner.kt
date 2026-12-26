package io.github.nikhil914.pdfapp.android

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import io.github.nikhil914.pdfapp.domain.PathStep
import io.github.nikhil914.pdfapp.domain.PdfPoint
import io.github.nikhil914.pdfapp.engine.GlyphOutliner

/** Letters as this device's fonts draw them. Colour emoji have no outline and stay blank. */
internal object PaintOutliner : GlyphOutliner {
    override fun outline(text: String, size: Float, bold: Boolean): List<PathStep> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textSize = size * DETAIL
        }
        val path = Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, path)
        // Each point is a fraction of the length followed by x and y; a jump keeps the same fraction.
        val points = path.approximate(ERROR)
        val steps = ArrayList<PathStep>()
        var previous = -1f
        for (index in points.indices step 3) {
            val at = PdfPoint(points[index + 1] / DETAIL, -points[index + 2] / DETAIL)
            steps += if (index == 0 || points[index] == previous) PathStep.Move(at) else PathStep.Line(at)
            previous = points[index]
        }
        return steps
    }

    /** Drawn larger and shrunk again, so that small text keeps round curves. */
    private const val DETAIL = 16f
    private const val ERROR = 0.25f
}
