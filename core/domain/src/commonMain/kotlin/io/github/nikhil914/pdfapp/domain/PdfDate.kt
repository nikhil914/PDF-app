package io.github.nikhil914.pdfapp.domain

/** Dates as PDF and XFDF write them: D:20261226192035+05'30'. Times are milliseconds since 1970. */
object PdfDate {
    private val pattern = Regex("""^(?:D:)?(\d{4})(\d\d)?(\d\d)?(\d\d)?(\d\d)?(\d\d)?(?:([Zz+-])(?:(\d\d)'?(\d\d)?'?)?)?.*""")

    fun format(millis: Long): String = "D:" + digits(millis) + "Z"

    /** 2026-12-26 19:20 UTC. */
    fun readable(millis: Long): String {
        val (year, month, day) = civil(millis.floorDiv(DAY))
        val minutes = millis.mod(DAY) / 60_000
        return "${pad(year, 4)}-${pad(month)}-${pad(day)} ${pad((minutes / 60).toInt())}:${pad((minutes % 60).toInt())} UTC"
    }

    fun parse(text: String): Long? {
        val parts = pattern.matchEntire(text.trim())?.groupValues ?: return null
        fun part(index: Int, default: Int) = parts[index].toIntOrNull() ?: default
        val month = part(2, 1)
        val day = part(3, 1)
        if (month !in 1..12 || day !in 1..31) return null
        val time = days(part(1, 1970), month, day) * DAY + (part(4, 0) * 3600L + part(5, 0) * 60L + part(6, 0)) * 1000
        val offset = (part(8, 0) * 60L + part(9, 0)) * 60_000
        return when (parts[7]) {
            "+" -> time - offset
            "-" -> time + offset
            else -> time
        }
    }

    private fun digits(millis: Long): String {
        val (year, month, day) = civil(millis.floorDiv(DAY))
        val seconds = (millis.mod(DAY) / 1000).toInt()
        return listOf(pad(year, 4), pad(month), pad(day)).joinToString("") +
            listOf(seconds / 3600, seconds / 60 % 60, seconds % 60).joinToString("") { pad(it) }
    }

    private fun pad(value: Int, length: Int = 2) = value.toString().padStart(length, '0')

    // Days since 1970 in the Gregorian calendar, counting years from March so leap days come last.
    private fun days(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = y.floorDiv(400L)
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        return era * 146_097 + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear - 719_468
    }

    private fun civil(days: Long): Triple<Int, Int, Int> {
        val shifted = days + 719_468
        val era = shifted.floorDiv(146_097L)
        val dayOfEra = shifted - era * 146_097
        val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val shiftedMonth = (5 * dayOfYear + 2) / 153
        val day = (dayOfYear - (153 * shiftedMonth + 2) / 5 + 1).toInt()
        val month = (if (shiftedMonth < 10) shiftedMonth + 3 else shiftedMonth - 9).toInt()
        val year = (yearOfEra + era * 400 + (if (month <= 2) 1 else 0)).toInt()
        return Triple(year, month, day)
    }

    private const val DAY = 86_400_000L
}
