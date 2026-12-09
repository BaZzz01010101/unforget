package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object Formats {
    private val locale = Locale.forLanguageTag("ru")
    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private val shortDate = DateTimeFormatter.ofPattern("d MMMM", locale)
    private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy", locale)

    fun dateTime(millis: Long): String {
        val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        val date = when (time.toLocalDate()) {
            today -> "сегодня"
            today.plusDays(1) -> "завтра"
            else -> (if (time.year == today.year) shortDate else fullDate).format(time)
        }
        return "$date ${clock.format(time)}"
    }

    fun duration(minutes: Long): String {
        if (minutes == 0L) return "В момент события"
        if (minutes < 60) return "$minutes мин"
        val hours = minutes / 60
        val remainder = minutes % 60
        return if (remainder == 0L) "$hours ч" else "$hours ч $remainder мин"
    }
}
