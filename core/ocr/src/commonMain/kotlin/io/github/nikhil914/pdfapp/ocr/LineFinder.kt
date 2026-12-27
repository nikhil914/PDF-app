package io.github.nikhil914.pdfapp.ocr

import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where a line of text is: a rectangle around ([centerX], [centerY]), turned by [angle], which is
 * never more than an eighth of a turn. [length] runs along the text.
 */
internal data class LineBox(val centerX: Float, val centerY: Float, val length: Float, val height: Float, val angle: Float) {
    val left: Float get() = centerX - length / 2
    val right: Float get() = centerX + length / 2
    val top: Float get() = centerY - height / 2
    val bottom: Float get() = centerY + height / 2
}

/** Finds lines of text with a PP-OCR detection network, which gives every pixel a chance of being text. */
internal class LineFinder(private val network: Network) {
    fun find(image: RasterImage): List<LineBox> {
        val scale = minOf(1f, LONGEST_SIDE / maxOf(image.width, image.height))
        val width = gridSize(image.width * scale)
        val height = gridSize(image.height * scale)
        val stepX = image.width / width.toFloat()
        val stepY = image.height / height.toFloat()
        val input = image.sample(0f, 0f, stepX, 0f, 0f, stepY, width, height)
        val chances = FloatArray(width * height)
        network.run(input, longArrayOf(1, 3, height.toLong(), width.toLong())) { row, values ->
            values.copyInto(chances, row * width, 0, width)
        }
        return linesIn(chances, width, height).map { box ->
            LineBox(box.centerX * stepX, box.centerY * stepY, box.length * stepX, box.height * stepY, box.angle)
        }
    }

    private fun gridSize(size: Float): Int = (size / GRID).roundToInt().coerceAtLeast(1) * GRID

    private companion object {
        const val LONGEST_SIDE = 1984f

        /** The network halves its input five times. */
        const val GRID = 32
    }
}

private const val TEXT_CHANCE = 0.3f
private const val LINE_CHANCE = 0.5f
private const val SMALLEST_SIDE = 3f

/** The network marks the core of each line; this much of area over outline is added around it. */
private const val GROWTH = 1.6f

/** The lines in a map of chances, one rectangle around each connected patch that is likely enough. */
internal fun linesIn(chances: FloatArray, width: Int, height: Int): List<LineBox> {
    val seen = BooleanArray(chances.size) { chances[it] <= TEXT_CHANCE }
    val stack = IntStack()
    val lines = ArrayList<LineBox>()
    for (start in chances.indices) {
        if (seen[start]) continue
        // The ends of each row are enough to enclose the patch.
        val rows = HashMap<Int, IntArray>()
        seen[start] = true
        stack.push(start)
        while (stack.isNotEmpty) {
            val at = stack.pop()
            val x = at % width
            val y = at / width
            val ends = rows.getOrPut(y) { intArrayOf(x, x) }
            if (x < ends[0]) ends[0] = x
            if (x > ends[1]) ends[1] = x
            for (nextY in maxOf(0, y - 1)..minOf(height - 1, y + 1)) {
                for (nextX in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                    val next = nextY * width + nextX
                    if (!seen[next]) {
                        seen[next] = true
                        stack.push(next)
                    }
                }
            }
        }
        val corners = ArrayList<Corner>(rows.size * 4)
        for ((y, ends) in rows) {
            corners += Corner(ends[0].toFloat(), y.toFloat())
            corners += Corner(ends[0].toFloat(), y + 1f)
            corners += Corner(ends[1] + 1f, y.toFloat())
            corners += Corner(ends[1] + 1f, y + 1f)
        }
        val box = smallestBox(corners)
        if (minOf(box.length, box.height) < SMALLEST_SIDE || box.meanOf(chances, width, height) < LINE_CHANCE) continue
        val margin = box.length * box.height * GROWTH / (2 * (box.length + box.height))
        lines += box.copy(length = box.length + 2 * margin, height = box.height + 2 * margin)
    }
    return lines
}

private class IntStack {
    private var items = IntArray(1024)
    private var size = 0
    val isNotEmpty: Boolean get() = size > 0

    fun push(item: Int) {
        if (size == items.size) items = items.copyOf(size * 2)
        items[size++] = item
    }

    fun pop(): Int = items[--size]
}

internal class Corner(val x: Float, val y: Float)

/** The rectangle of least area around [points]. One of its sides lies along a side of their hull. */
internal fun smallestBox(points: List<Corner>): LineBox {
    val hull = hullOf(points)
    var best: LineBox? = null
    for (index in hull.indices) {
        val from = hull[index]
        val to = hull[(index + 1) % hull.size]
        // Any side will do, so the turn that keeps the text closest to level is taken.
        var angle = atan2(to.y - from.y, to.x - from.x)
        val quarter = (PI / 2).toFloat()
        angle -= (angle / quarter).roundToInt() * quarter
        val along = cos(angle)
        val across = sin(angle)
        var minAlong = Float.MAX_VALUE
        var maxAlong = -Float.MAX_VALUE
        var minAcross = Float.MAX_VALUE
        var maxAcross = -Float.MAX_VALUE
        for (point in hull) {
            val u = point.x * along + point.y * across
            val v = point.y * along - point.x * across
            minAlong = minOf(minAlong, u)
            maxAlong = maxOf(maxAlong, u)
            minAcross = minOf(minAcross, v)
            maxAcross = maxOf(maxAcross, v)
        }
        val length = maxAlong - minAlong
        val height = maxAcross - minAcross
        if (best == null || length * height < best.length * best.height) {
            val u = (minAlong + maxAlong) / 2
            val v = (minAcross + maxAcross) / 2
            best = LineBox(u * along - v * across, u * across + v * along, length, height, angle)
        }
    }
    return checkNotNull(best) { "no points" }
}

private fun hullOf(points: List<Corner>): List<Corner> {
    val sorted = points.sortedWith(compareBy({ it.x }, { it.y }))
    fun half(items: List<Corner>): List<Corner> {
        val chain = ArrayList<Corner>()
        for (point in items) {
            while (chain.size >= 2) {
                val a = chain[chain.size - 2]
                val b = chain[chain.size - 1]
                if ((b.x - a.x) * (point.y - a.y) - (b.y - a.y) * (point.x - a.x) > 0) break
                chain.removeAt(chain.lastIndex)
            }
            chain += point
        }
        return chain.dropLast(1)
    }
    return half(sorted) + half(sorted.asReversed())
}

private fun LineBox.meanOf(chances: FloatArray, width: Int, height: Int): Float {
    val along = cos(angle)
    val across = sin(angle)
    val reachX = (length * abs(along) + height * abs(across)) / 2
    val reachY = (length * abs(across) + height * abs(along)) / 2
    var sum = 0f
    var count = 0
    for (y in (centerY - reachY).toInt().coerceAtLeast(0)..(centerY + reachY).toInt().coerceAtMost(height - 1)) {
        for (x in (centerX - reachX).toInt().coerceAtLeast(0)..(centerX + reachX).toInt().coerceAtMost(width - 1)) {
            val dx = x + 0.5f - centerX
            val dy = y + 0.5f - centerY
            if (abs(dx * along + dy * across) > length / 2 || abs(dy * along - dx * across) > this.height / 2) continue
            sum += chances[y * width + x]
            count++
        }
    }
    return if (count == 0) 0f else sum / count
}
