package io.github.nikhil914.pdfapp.engine.kite

import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.yuroyami.kitepdf.core.font.FontSpec
import io.github.yuroyami.kitepdf.core.font.TextGlyph
import io.github.yuroyami.kitepdf.core.render.KiteBlendMode
import io.github.yuroyami.kitepdf.core.render.KiteCanvas
import io.github.yuroyami.kitepdf.core.render.KiteImageData
import io.github.yuroyami.kitepdf.core.render.KiteMatrix
import io.github.yuroyami.kitepdf.core.render.KitePath
import io.github.yuroyami.kitepdf.core.render.RgbColor

/** Draws nothing and notes where pictures would go. */
internal class ImageFinder : KiteCanvas {
    val found = ArrayList<PdfRect>()

    /** A picture fills the unit square before [ctm] places it. */
    override fun drawImage(image: KiteImageData, ctm: KiteMatrix, alpha: Double) {
        val corners = listOf(0.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0).map { (x, y) -> ctm.transformPoint(x, y) }
        found += PdfRect(
            left = corners.minOf { it.first }.toFloat(),
            bottom = corners.minOf { it.second }.toFloat(),
            right = corners.maxOf { it.first }.toFloat(),
            top = corners.maxOf { it.second }.toFloat(),
        )
    }

    override fun drawImage(image: KiteImageData, ctm: KiteMatrix, alpha: Double, blendMode: KiteBlendMode) =
        drawImage(image, ctm, alpha)

    override fun beginPage(widthPt: Double, heightPt: Double, deviceCtm: KiteMatrix) = Unit

    override fun endPage() = Unit

    override fun fillPath(
        path: KitePath,
        ctm: KiteMatrix,
        color: RgbColor,
        evenOdd: Boolean,
        alpha: Double,
        blendMode: KiteBlendMode,
    ) = Unit

    override fun strokePath(
        path: KitePath,
        ctm: KiteMatrix,
        color: RgbColor,
        lineWidth: Double,
        alpha: Double,
        blendMode: KiteBlendMode,
        dashArray: List<Double>?,
        dashPhase: Double,
        lineCap: Int,
        lineJoin: Int,
        miterLimit: Double,
    ) = Unit

    override fun drawGlyphs(
        glyphs: List<TextGlyph>,
        fontSize: Double,
        unitsPerEm: Int,
        hasOutlines: Boolean,
        fontSpec: FontSpec,
        textToDevice: KiteMatrix,
        color: RgbColor,
        alpha: Double,
        blendMode: KiteBlendMode,
    ) = Unit

    override fun pushClip(path: KitePath, ctm: KiteMatrix, evenOdd: Boolean) = Unit

    override fun popClip() = Unit
}
