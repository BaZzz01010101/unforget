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

internal fun timingHint(event: ZonedDateTime?, signal: ZonedDateTime?, now: Instant): Int? = when {
    event == null -> R.string.event_required
    signal == null -> R.string.signal_required
    signal > event -> R.string.after_event
    !signal.toInstant().isAfter(now) -> R.string.past_signal
    else -> null
}
