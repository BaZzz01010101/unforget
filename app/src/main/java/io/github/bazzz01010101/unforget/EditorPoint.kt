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
        if (date != null && time != null || other.date == null || other.time == null) return this
        val filled = EditorPoint(date ?: other.date, time ?: other.time)
        return if (filled.date == other.date && filled.time == other.time) other else filled
    }

    // A fully specified local time can still fall into a daylight saving gap.
    fun missingHint(isEvent: Boolean): Int = when {
        date == null -> if (isEvent) R.string.event_date_required else R.string.signal_date_required
        time == null -> if (isEvent) R.string.event_required else R.string.signal_required
        else -> R.string.time_gap
    }

    fun at(zone: ZoneId): ZonedDateTime? {
        if (date == null || time == null) return null
        val local = date.atTime(time)
        return ZonedDateTime.ofLocal(local, zone, offset).takeIf { it.toLocalDateTime() == local }
    }
}

/** Keep an invalid signal fixed so moving the event can resolve the conflict. */
internal fun EditorPoint.afterEventEdit(event: EditorPoint, advance: Long, zone: ZoneId): EditorPoint {
    val at = event.at(zone) ?: return this
    if (this != EditorPoint() && this.at(zone) == null) return fillFrom(event)
    return if (advance in 0L..MAX_ADVANCE_MINUTES.toLong()) EditorPoint(at.minusMinutes(advance)) else this
}

// Drafts can contain dictated intervals that the editor still needs the user to correct.
// Keep strict validation for persisted reminders and imports.
internal fun restoreDraftAlert(encoded: String): AlertRule =
    encoded.toLongOrNull()?.let { AlertRule(it) } ?: AlertRule.decode(encoded)

internal fun timingHint(event: ZonedDateTime?, signal: ZonedDateTime?, now: Instant): Int? = when {
    event == null -> R.string.event_required
    signal == null -> R.string.signal_required
    signal > event -> R.string.after_event
    !signal.toInstant().isAfter(now) -> R.string.past_signal
    else -> null
}
