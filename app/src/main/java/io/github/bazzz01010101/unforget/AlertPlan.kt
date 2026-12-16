package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Elapsed minutes before an event, or a wall clock on its day or a preceding date. */
internal data class AlertRule(val minutes: Long = 0, val clock: LocalTime? = null, val days: Int = 0) {
    fun at(event: ZonedDateTime): ZonedDateTime = if (clock == null) event.minusMinutes(minutes)
        else event.toLocalDate().minusDays(days.toLong()).atTime(clock).atZone(event.zone)

    fun encode() = if (clock == null) minutes.toString() else "$days@$clock"

    companion object {
        fun decode(value: String): AlertRule {
            if ('@' !in value) return AlertRule(value.toLong().also { require(it in 0..MAX_ADVANCE_MINUTES.toLong()) })
            val days = value.substringBefore('@').toInt().also { require(it in 0..1) }
            return AlertRule(clock = LocalTime.parse(value.substringAfter('@')), days = days)
        }
    }
}

internal fun List<AlertRule>.deadlines(event: ZonedDateTime) =
    map { it.at(event).toInstant().toEpochMilli() }.distinct().sorted()

internal fun Reminder.deadlines() = alerts.deadlines(Instant.ofEpochMilli(eventAt).atZone(scheduledZone ?: ZoneId.systemDefault()))

/** Scheduled alerts only. A retry or snooze never becomes a new item in this list. */
internal val Reminder.followingAlert: Long? get() = deadlines().getOrNull(alertIndex + 1)

internal fun Reminder.acknowledge(): Reminder? {
    val following = followingAlert ?: return null
    return copy(nextAlertAt = following, alertIndex = alertIndex + 1, attempts = 0,
        fired = false, triggeredAt = 0, revision = revision + 1)
}

internal fun Reminder.startAlerts(event: ZonedDateTime, earliest: Long = Long.MIN_VALUE): Reminder {
    if (alerts.isEmpty()) return this
    val times = alerts.deadlines(event)
    val index = times.indexOfFirst { it >= earliest }.takeIf { it >= 0 } ?: times.lastIndex
    return copy(alertIndex = index, attempts = 0, nextAlertAt = times[index])
}

internal fun SpokenInterval.alertRule(): AlertRule? {
    if (months != 0L) return null
    return AlertRule((weeks * 7 + days) * 1440 + minutes)
}

/** Consume a complete list only. Leave unrelated speech to the normal date and title parser. */
internal fun parseAlertList(input: String, verb: Regex, separator: Regex,
                            parsePart: (String) -> AlertRule?): Pair<String, List<AlertRule>>? {
    for (match in verb.findAll(input)) {
        val suffix = input.substring(match.range.last + 1).trim().trimEnd('.', '!', '?')
        val parts = separator.split(suffix)
        val alerts = parts.mapNotNull { parsePart(it.lowercase().trim()) }
        if (alerts.size != parts.size || alerts.size == 1 && alerts.single().clock == null) continue
        return input.substring(0, match.range.first).trimEnd(' ', '.', ',', ':') to alerts.distinct()
    }
    return null
}

internal fun Draft.withAlerts(rules: List<AlertRule>, zone: ZoneId): Draft {
    val event = date?.atTime(time ?: LocalTime.NOON)?.atZone(zone)
    val lead = if (event == null) 0 else (event.toInstant().toEpochMilli() - rules.deadlines(event).first()) / 60_000
    return copy(alerts = rules, advanceMinutes = lead)
}
