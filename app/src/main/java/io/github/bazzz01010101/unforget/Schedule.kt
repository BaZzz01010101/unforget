package io.github.bazzz01010101.unforget

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal data class Reminder(
    val id: Int,
    val title: String,
    val eventAt: Long,
    val nextAlertAt: Long,
    val advanceMinutes: Long = 0,
    val timer: Boolean = false,
    val fired: Boolean = false,
    val revision: Long = 1
) {
    fun snooze(now: Instant, minutes: Long) = copy(
        nextAlertAt = now.plus(Duration.ofMinutes(minutes)).toEpochMilli(),
        fired = false,
        revision = revision + 1
    )

    fun withEvent(event: ZonedDateTime) = copy(
        eventAt = event.toInstant().toEpochMilli(),
        nextAlertAt = event.toInstant().minus(Duration.ofMinutes(advanceMinutes)).toEpochMilli(),
        fired = false,
        revision = revision + 1
    )

    fun moveToDay(date: LocalDate, zone: ZoneId): Reminder {
        val time = Instant.ofEpochMilli(eventAt).atZone(zone).toLocalTime()
        return withEvent(LocalDateTime.of(date, time).atZone(zone))
    }
}

internal data class Draft(
    val title: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val advanceMinutes: Long = 0
)

internal object TimerScale {
    val defaults = listOf(5, 10, 15, 30, 60, 120)
    val values = (1..10).toList() + (15..60 step 5) + (75..180 step 15) +
        (210..360 step 30) + (420..720 step 60)
}

internal fun nextTime(hour: Int, minute: Int, explicit24Hour: Boolean, now: ZonedDateTime): ZonedDateTime {
    val date = now.toLocalDate()
    val morning = date.atTime(hour, minute).atZone(now.zone)
    if (morning.isAfter(now)) return morning
    if (!explicit24Hour && hour in 1..11) {
        val evening = date.atTime(hour + 12, minute).atZone(now.zone)
        if (evening.isAfter(now)) return evening
    }
    return date.plusDays(1).atTime(hour, minute).atZone(now.zone)
}
