package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal data class EditorPoint(
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val offset: java.time.ZoneOffset? = null
) {
    constructor(at: ZonedDateTime) : this(at.toLocalDate(), at.toLocalTime(), at.offset)
    fun fillFrom(other: EditorPoint): EditorPoint {
        if (other.date == null || other.time == null) return this
        return EditorPoint(date ?: other.date, time ?: other.time)
    }

    fun at(zone: ZoneId): ZonedDateTime? {
        if (date == null || time == null) return null
        val local = date.atTime(time)
        return ZonedDateTime.ofLocal(local, zone, offset).takeIf { it.toLocalDateTime() == local }
    }
}

internal fun timingHint(event: ZonedDateTime?, signal: ZonedDateTime?, now: Instant): String? = when {
    event == null -> "Укажи время события"
    signal == null -> "Укажи время сигнала"
    signal > event -> "Сигнал позже события"
    !signal.toInstant().isAfter(now) -> "Время сигнала прошло"
    else -> null
}
