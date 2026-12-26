package io.github.nikhil914.pdfapp.domain

data class CalendarDate(val year: Int, val month: Int, val day: Int) {
    /** Days since 1970-01-01 in the Gregorian calendar. */
    fun toEpochDay(): Long {
        val y = if (month <= 2) year - 1L else year.toLong()
        val era = y.floorDiv(400L)
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
        return era * 146_097 + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear - 719_468
    }

    companion object {
        fun of(year: Int, month: Int, day: Int): CalendarDate? =
            CalendarDate(year, month, day).takeIf { month in 1..12 && day in 1..daysIn(year, month) }

        fun ofEpochDay(epochDay: Long): CalendarDate {
            val z = epochDay + 719_468
            val era = z.floorDiv(146_097L)
            val dayOfEra = z - era * 146_097
            val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
            val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
            val shifted = (5 * dayOfYear + 2) / 153
            val month = (if (shifted < 10) shifted + 3 else shifted - 9).toInt()
            val year = yearOfEra + era * 400 + if (month <= 2) 1 else 0
            return CalendarDate(year.toInt(), month, (dayOfYear - (153 * shifted + 2) / 5 + 1).toInt())
        }

        private fun daysIn(year: Int, month: Int): Int = when (month) {
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
    }
}

/** A date layout as PDF forms write it, such as `dd/mm/yyyy` or `mmm d, yyyy`. */
class DatePattern private constructor(val text: String, private val parts: List<Part>) {
    private sealed interface Part {
        data class Literal(val text: String) : Part

        data class Symbol(val letter: Char, val length: Int) : Part
    }

    fun format(date: CalendarDate): String = parts.joinToString("") { part ->
        when (part) {
            is Part.Literal -> part.text
            is Part.Symbol -> when (part.letter) {
                'd' -> date.day.toString().padStart(part.length, '0')
                'm' -> when (part.length) {
                    3 -> MONTHS[date.month - 1].take(3)
                    4 -> MONTHS[date.month - 1]
                    else -> date.month.toString().padStart(part.length, '0')
                }
                else -> if (part.length == 2) (date.year % 100).toString().padStart(2, '0') else date.year.toString().padStart(4, '0')
            }
        }
    }

    /** The date [value] spells in this layout. Leading zeros are optional; two-digit years fall in 1950 to 2049. */
    fun parse(value: String): CalendarDate? {
        val input = value.trim()
        var at = 0
        var year = 0
        var month = 0
        var day = 0
        for (part in parts) {
            when (part) {
                is Part.Literal -> {
                    if (!input.startsWith(part.text, at)) return null
                    at += part.text.length
                }
                is Part.Symbol -> if (part.letter == 'm' && part.length >= 3) {
                    val name = input.drop(at).takeWhile { it.isLetter() }
                    val index = MONTHS.indexOfFirst { it.equals(name, true) || (name.length == 3 && it.startsWith(name, true)) }
                    if (index < 0) return null
                    month = index + 1
                    at += name.length
                } else {
                    val limit = if (part.letter == 'y') part.length else 2
                    val digits = input.drop(at).take(limit).takeWhile { it in '0'..'9' }
                    if (digits.isEmpty() || (part.letter == 'y' && digits.length != part.length)) return null
                    at += digits.length
                    val number = digits.toInt()
                    when (part.letter) {
                        'd' -> day = number
                        'm' -> month = number
                        else -> year = if (part.length == 4) number else if (number < 50) 2000 + number else 1900 + number
                    }
                }
            }
        }
        return if (at == input.length) CalendarDate.of(year, month, day) else null
    }

    override fun equals(other: Any?): Boolean = other is DatePattern && other.text == text

    override fun hashCode(): Int = text.hashCode()

    override fun toString(): String = text

    companion object {
        private val MONTHS = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )

        /** Null for a layout that is not a whole calendar date, such as one with a time or a weekday. */
        fun of(text: String): DatePattern? {
            val parts = ArrayList<Part>()
            var at = 0
            while (at < text.length) {
                val letter = text[at]
                var end = at
                while (end < text.length && text[end] == letter) end++
                if (letter.isLetter()) {
                    val known = when (letter) {
                        'd' -> end - at <= 2
                        'm' -> end - at <= 4
                        'y' -> end - at == 2 || end - at == 4
                        else -> false
                    }
                    if (!known) return null
                    parts += Part.Symbol(letter, end - at)
                } else {
                    parts += Part.Literal(text.substring(at, end))
                }
                at = end
            }
            val letters = parts.filterIsInstance<Part.Symbol>().map { it.letter }.sorted()
            return if (letters == listOf('d', 'm', 'y')) DatePattern(text, parts) else null
        }
    }
}
