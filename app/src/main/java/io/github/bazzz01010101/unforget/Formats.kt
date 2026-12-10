package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object Formats {
    private val locale = Locale.forLanguageTag("ru")
    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private val longDay = DateTimeFormatter.ofPattern("EE, d MMMM", locale)
    private val longDayWithYear = DateTimeFormatter.ofPattern("EE, d MMMM yyyy", locale)
    private val shortDay = DateTimeFormatter.ofPattern("EE, d MMM", locale)
    private val shortDayWithYear = DateTimeFormatter.ofPattern("EE, d MMM yyyy", locale)

    /** Event date and time, such as today at 14:00 or Fri, December 12 at 14:00. */
    fun dateTime(millis: Long): String {
        val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        return "${day(time.toLocalDate(), longDay, longDayWithYear)} в ${clock.format(time)}"
    }

    /** A compact picker date such as tomorrow or Fri, Dec 12. */
    fun date(date: LocalDate) = day(date, shortDay, shortDayWithYear)

    private fun day(date: LocalDate, sameYear: DateTimeFormatter, otherYear: DateTimeFormatter): String {
        val today = LocalDate.now()
        return when (date) {
            today -> "сегодня"
            today.plusDays(1) -> "завтра"
            else -> (if (date.year == today.year) sameYear else otherYear).format(date)
        }
    }

    fun secondsLeft(millis: Long): Long = ((millis + 999) / 1000).coerceIn(1, 59)

    fun duration(minutes: Long): String {
        if (minutes == 0L) return "В момент события"
        if (minutes < 60) return "$minutes мин"
        val hours = minutes / 60
        val remainder = minutes % 60
        return if (remainder == 0L) "$hours ч" else "$hours ч $remainder мин"
    }

    /** Select the Russian noun form for singular, few or many. */
    fun count(value: Int, one: String, few: String, many: String): String {
        val word = when {
            value % 100 in 11..14 -> many
            value % 10 == 1 -> one
            value % 10 in 2..4 -> few
            else -> many
        }
        return "$value $word"
    }
}
