package io.github.nikhil914.pdfapp.ocr

import io.github.nikhil914.pdfapp.assist.RecognizedLine
import io.github.nikhil914.pdfapp.assist.RecognizedWord
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.RasterImage
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Reads one line of text at a time with a PP-OCR recognition network. */
internal class LineReader(private val network: Network) {
    /** The network answers with a chance for "nothing here", for each of these, and for a space. */
    private val letters = checkNotNull(network.metadata("character")) { "the model names no characters" }.trimEnd('\n').split('\n')

    /** Null when there is no text, or none that can be told with some certainty. */
    fun read(image: RasterImage, line: LineBox): RecognizedLine? {
        val width = (HEIGHT * line.length / line.height).roundToInt().coerceIn(NARROWEST, WIDEST)
        val stepAlong = line.length / width
        val stepAcross = line.height / HEIGHT
        val along = cos(line.angle)
        val across = sin(line.angle)
        val input = image.sample(
            x = line.centerX - (line.length * along - line.height * across) / 2,
            y = line.centerY - (line.length * across + line.height * along) / 2,
            rightX = stepAlong * along,
            rightY = stepAlong * across,
            downX = -stepAcross * across,
            downY = stepAcross * along,
            width = width,
            height = HEIGHT,
        )
        val steps = ArrayList<Step>()
        network.run(input, longArrayOf(1, 3, HEIGHT.toLong(), width.toLong())) { _, chances ->
            var best = 0
            for (index in chances.indices) if (chances[index] > chances[best]) best = index
            steps += Step(best, chances[best])
        }
        val read = lettersOf(steps)
        if (read.isEmpty() || read.map { it.chance }.average() < LEAST_CHANCE) return null
        val words = wordsOf(read).map { word ->
            val middle = ((word.start + word.end) / 2 - 0.5f) * line.length
            val x = line.centerX + middle * along
            val y = line.centerY + middle * across
            val half = (word.end - word.start) * line.length / 2
            RecognizedWord(word.text, ViewRect(x - half, y - line.height / 2, x + half, y + line.height / 2), word.chance)
        }
        return if (words.isEmpty()) null else RecognizedLine(words)
    }

    /** A letter spreads over several steps; the same letter twice has an empty step in between. */
    private fun lettersOf(steps: List<Step>): List<Letter> {
        val found = ArrayList<Letter>()
        var at = 0
        while (at < steps.size) {
            var end = at
            while (end + 1 < steps.size && steps[end + 1].index == steps[at].index) end++
            val index = steps[at].index
            if (index != NOTHING) {
                val text = letters.getOrElse(index - 1) { " " }
                found += Letter(text, (at + end + 1) / 2f / steps.size, (at..end).maxOf { steps[it].chance })
            }
            at = end + 1
        }
        return found
    }

    private class Step(val index: Int, val chance: Float)

    private companion object {
        const val HEIGHT = 48
        const val NARROWEST = 16
        const val WIDEST = 3200
        const val NOTHING = 0
        const val LEAST_CHANCE = 0.5
    }
}

/** [middle] is a share of the line's length. */
internal class Letter(val text: String, val middle: Float, val chance: Float)

internal class Word(val text: String, val start: Float, val end: Float, val chance: Float)

/** Splits a line at its spaces. The network tells only the middle of each letter, so the ends are estimated from the gaps. */
internal fun wordsOf(letters: List<Letter>): List<Word> {
    val words = ArrayList<Word>()
    var first = 0
    while (first < letters.size) {
        if (letters[first].text.isBlank()) {
            first++
            continue
        }
        var last = first
        while (last + 1 < letters.size && letters[last + 1].text.isNotBlank()) last++
        val group = letters.subList(first, last + 1)
        // Half of a wide letter, for the ends of the line, which often start with a capital.
        val half = if (last > first) (letters[last].middle - letters[first].middle) / (last - first) * WIDE_HALF else null
        fun edge(letter: Letter, beyond: Letter?, limit: Float): Float = when {
            beyond != null -> letter.middle + (beyond.middle - letter.middle) * LETTER_SHARE
            half != null -> if (limit > letter.middle) minOf(limit, letter.middle + half) else maxOf(limit, letter.middle - half)
            else -> limit
        }
        words += Word(
            text = group.joinToString("") { it.text },
            start = edge(letters[first], letters.getOrNull(first - 1), 0f),
            end = edge(letters[last], letters.getOrNull(last + 1), 1f),
            chance = group.map { it.chance }.average().toFloat(),
        )
        first = last + 1
    }
    return words
}

/** From the middle of a letter to the middle of the space beside it, this much belongs to the letter. Wide letters need most of it. */
private const val LETTER_SHARE = 0.8f

/** In widths of an average letter. */
private const val WIDE_HALF = 0.8f
