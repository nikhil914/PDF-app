package io.github.nikhil914.pdfapp.scan

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** A place in a photo, from 0 at its left or top edge to 1 at the opposite one. */
@Serializable
data class Corner(val x: Float, val y: Float)

/** Where a sheet of paper lies in a photo. */
@Serializable
data class Quad(val topLeft: Corner, val topRight: Corner, val bottomRight: Corner, val bottomLeft: Corner) {
    /** Clockwise from the top left. */
    val corners: List<Corner> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    val area: Float
        get() {
            val points = corners
            var doubled = 0f
            for (index in points.indices) {
                val next = points[(index + 1) % SIDES]
                doubled += points[index].x * next.y - next.x * points[index].y
            }
            return doubled / 2
        }

    /** Every corner points outwards and there is something inside. Anything else cannot be straightened. */
    val isUsable: Boolean
        get() {
            val points = corners
            return area >= SMALLEST && points.indices.all { index ->
                turn(points[index], points[(index + 1) % SIDES], points[(index + 2) % SIDES]) > 0f
            }
        }

    /** Moves the corner at [index] of [corners] as far as the photo reaches. Unchanged when the result would fold over. */
    fun move(index: Int, x: Float, y: Float): Quad {
        val points = corners.toMutableList()
        points[index] = Corner(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        return of(points).takeIf { it.isUsable } ?: this
    }

    /** The same sheet, but with the corner that is at the top left after [quarterTurns] clockwise in first place. */
    fun turned(quarterTurns: Int): Quad = corners.let { points -> of(List(SIDES) { points[(it - quarterTurns).mod(SIDES)] }) }

    fun isNear(other: Quad, distance: Float): Boolean =
        corners.zip(other.corners).all { (one, two) -> abs(one.x - two.x) <= distance && abs(one.y - two.y) <= distance }

    companion object {
        /** The whole photo. */
        val Whole = Quad(Corner(0f, 0f), Corner(1f, 0f), Corner(1f, 1f), Corner(0f, 1f))

        internal fun of(corners: List<Corner>) = Quad(corners[0], corners[1], corners[2], corners[3])

        /** Above zero when the way from [a] over [b] to [c] turns clockwise. */
        internal fun turn(a: Corner, b: Corner, c: Corner): Float = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)

        private const val SIDES = 4
        private const val SMALLEST = 0.004f
    }
}
