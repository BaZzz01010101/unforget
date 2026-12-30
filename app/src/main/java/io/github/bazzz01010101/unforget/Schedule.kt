package io.github.bazzz01010101.unforget

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal const val MAX_ADVANCE_MINUTES = 7 * 24 * 60
private const val ADVANCE_ALERT_ATTEMPTS = 3

internal enum class EventList(val label: Int) {
    ACTIVE(R.string.active), COMPLETED(R.string.completed), TRASH(R.string.trash)
}

internal data class Reminder(
    val id: Int,
    val title: String,
    val eventAt: Long,
    val nextAlertAt: Long,
    val advanceMinutes: Long = 0,
    val timer: Boolean = false,
    val fired: Boolean = false,
    val revision: Long = 1,
    val recurrence: Recurrence = Recurrence.ONCE,
    val seriesAnchor: LocalDateTime? = null,
    val list: EventList = EventList.ACTIVE,
    val archivedAt: Long = 0,
    val triggeredAt: Long = 0,
    val localTime: Boolean = !timer && !recurrence.once,
    val scheduledZone: ZoneId? = null,
    val generatedTimerMinutes: Int? = null,
    val alerts: List<AlertRule> = emptyList(),
    val alertIndex: Int = 0,
    val attempts: Int = 0,
    // Zero means unknown (legacy records) or never edited. Delivery and recurrence keep both times.
    val createdAt: Long = 0,
    val editedAt: Long = 0
) {
    /** Wall-clock correction within one boot. A fired notification must keep its action revision. */
    fun adjustTimer(delta: Long): Reminder {
        if (!timer || list != EventList.ACTIVE || delta == 0L) return this
        return copy(eventAt = if (fired || eventAt != nextAlertAt) eventAt else eventAt + delta,
            nextAlertAt = nextAlertAt + delta, revision = if (fired) revision else revision + 1)
    }

    fun fireIfDue(now: Long, repeatMinutes: Int): Reminder? {
        if (list != EventList.ACTIVE || nextAlertAt > now + 500) return null
        // A late wakeup may cover several alerts. Ring once for the latest due one.
        val times = deadlines()
        val index = maxOf(alertIndex, times.indexOfLast { it <= now + 500 })
        val following = times.getOrNull(index + 1)
        val count = if (following == null) 0 else if (index == alertIndex) attempts + 1 else 1
        val retry = now + repeatMinutes * 60_000L
        val deadline = if (following == null) retry else if (count >= ADVANCE_ALERT_ATTEMPTS) following else minOf(retry, following)
        val trigger = if (index != alertIndex) times[index] else triggeredAt.takeIf { fired && it > 0 } ?: nextAlertAt
        return copy(fired = true, triggeredAt = trigger, alertIndex = index, attempts = count,
            nextAlertAt = deadline, revision = revision + 1)
    }

    fun archived(destination: EventList, now: Long): Reminder {
        require(list == EventList.ACTIVE && destination != EventList.ACTIVE)
        // The retry after an unanswered alarm is not the originally requested signal.
        val signal = if (fired) triggeredAt.takeIf { it > 0 } ?: minOf(nextAlertAt, now) else nextAlertAt
        return copy(list = destination, archivedAt = now, nextAlertAt = signal, revision = revision + 1)
    }

    fun canReactivate(now: Long) = eventAt > now && nextAlertAt > now

    fun expiresAt(days: Int): Long? = if (list == EventList.ACTIVE || days == 0) null
        else archivedAt + Duration.ofDays(days.toLong()).toMillis()

    fun snooze(now: Instant, minutes: Long) = snoozeUntil(now.plus(Duration.ofMinutes(minutes)).toEpochMilli())

    fun snoozeUntil(deadline: Long) = copy(
        nextAlertAt = minOf(deadline, followingAlert ?: Long.MAX_VALUE),
        attempts = 0,
        fired = false,
        triggeredAt = 0,
        revision = revision + 1
    )

    fun withEvent(event: ZonedDateTime, earliest: Long = Long.MIN_VALUE) = copy(
        scheduledZone = if (localTime) event.zone else scheduledZone ?: event.zone,
        eventAt = event.toInstant().toEpochMilli(),
        nextAlertAt = event.toInstant().minus(Duration.ofMinutes(advanceMinutes)).toEpochMilli(),
        fired = false,
        triggeredAt = 0,
        revision = revision + 1
    ).startAlerts(earliest)

    /** Keep wall time across travel, but leave snoozes and unanswered retries on their own deadlines. */
    fun inZone(zone: ZoneId): Reminder {
        val old = scheduledZone ?: return copy(scheduledZone = zone)
        if (!localTime || timer || old == zone) return this
        val shifted = Instant.ofEpochMilli(eventAt).atZone(old).withZoneSameLocal(zone).toInstant().toEpochMilli()
        if (alerts.isNotEmpty()) {
            val changed = copy(eventAt = shifted, scheduledZone = zone)
            val times = changed.deadlines()
            val index = alertIndex.coerceAtMost(times.lastIndex)
            val following = times.getOrNull(index + 1)
            val pending = when {
                // After the final retry the deadline is the next planned alert, not an elapsed delay.
                fired && attempts >= ADVANCE_ALERT_ATTEMPTS && following != null -> following
                !fired && nextAlertAt == deadlines().getOrNull(alertIndex) -> times[index]
                else -> nextAlertAt
            }
            return changed.copy(alertIndex = index, nextAlertAt = minOf(pending, following ?: Long.MAX_VALUE),
                revision = if (fired) revision else revision + 1)
        }
        val regular = !fired && nextAlertAt == eventAt - advanceMinutes * 60_000
        return copy(eventAt = shifted, scheduledZone = zone,
            nextAlertAt = if (regular) shifted - advanceMinutes * 60_000 else nextAlertAt,
            revision = if (fired || shifted == eventAt) revision else revision + 1)
    }

    fun nextInSeries(now: Instant, zone: ZoneId): Reminder? {
        if (recurrence.once) return null
        val seriesZone = if (localTime) zone else scheduledZone ?: zone
        val current = Instant.ofEpochMilli(eventAt).atZone(seriesZone)
        val anchor = seriesAnchor ?: current.toLocalDateTime()
        val threshold = maxOf(current.toInstant(), now)
        val event = recurrence.next(threshold.atZone(seriesZone), anchor)
        val next = withEvent(event, now.toEpochMilli())
        return next.copy(seriesAnchor = anchor, nextAlertAt = maxOf(next.nextAlertAt, now.toEpochMilli()))
    }

    /** Only the explicit Move action changes the edit date. Snoozing until tomorrow uses moveToDay. */
    fun movedBy(minutes: Int, zone: ZoneId): Reminder {
        val event = Instant.ofEpochMilli(eventAt).atZone(zone)
        val moved = event.plusDays((minutes / 1440).toLong()).plusMinutes((minutes % 1440).toLong())
        return moveOccurrence(moved).copy(editedAt = System.currentTimeMillis())
    }

    fun moveToDay(date: LocalDate, zone: ZoneId): Reminder {
        val time = Instant.ofEpochMilli(eventAt).atZone(zone).toLocalTime()
        return moveOccurrence(LocalDateTime.of(date, time).atZone(zone))
    }

    private fun moveOccurrence(event: ZonedDateTime): Reminder {
        val moved = withEvent(event, System.currentTimeMillis())
        if (recurrence.once || seriesAnchor != null) return moved
        return moved.copy(seriesAnchor = Instant.ofEpochMilli(eventAt).atZone(moved.scheduledZone ?: event.zone).toLocalDateTime())
    }

    /** An explicit move can overlap another occurrence. Snoozes never split the series. */
    fun continuationAfterMove(moved: Reminder, now: Instant, zone: ZoneId): Reminder? {
        val next = nextInSeries(now, zone) ?: return null
        return next.takeIf { moved.eventAt >= it.eventAt || moved.nextAlertAt >= it.nextAlertAt }
    }
}

internal const val MAX_SNOOZE_MINUTES = 720
private const val MIN_SNOOZE_WINDOW = 5

internal data class SnoozeOptions(val maxMinutes: Int, val tomorrow: Reminder?, val refreshAt: Long? = null)

/** Anchor the boundary to this occurrence, even if an old notification is tapped after the next one was due. */
internal fun Reminder.snoozeOptions(now: Instant, zone: ZoneId): SnoozeOptions {
    val date = now.atZone(zone).toLocalDate().plusDays(1)
    val time = Instant.ofEpochMilli(eventAt).atZone(zone).toLocalTime()
    val target = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    val next = nextInSeries(Instant.ofEpochMilli(eventAt), zone)
    if (next == null) {
        val tomorrow = if (alerts.isEmpty()) moveToDay(date, zone) else snoozeUntil(target)
        return SnoozeOptions(MAX_SNOOZE_MINUTES, tomorrow)
    }

    val following = followingAlert
    val boundary = minOf(next.nextAlertAt, following ?: Long.MAX_VALUE)
    val remaining = boundary - now.toEpochMilli()
    if (remaining <= MIN_SNOOZE_WINDOW * 60_000L ||
        (recurrence.intraday && recurrence.stepMinutes <= MIN_SNOOZE_WINDOW)) {
        return SnoozeOptions(0, null)
    }

    // Only whole minutes strictly before the next signal are selectable.
    val max = minOf((remaining - 1) / 60_000, MAX_SNOOZE_MINUTES.toLong()).toInt()
    val tomorrow = when {
        following != null -> null
        target == next.eventAt -> next
        target >= boundary -> null
        else -> {
            // Keep the series anchor and do not replay warnings already handled today.
            val moved = moveToDay(date, zone)
            moved.copy(nextAlertAt = target, alertIndex = moved.deadlines().lastIndex.coerceAtLeast(0))
        }
    }
    val midnight = date.atStartOfDay(zone).toInstant().toEpochMilli()
    return SnoozeOptions(max, tomorrow, minOf(midnight, boundary - max * 60_000L))
}

/** The next three occurrences after the one on the card, in chronological order. */
internal fun Reminder.upcomingEvents(now: Instant, zone: ZoneId): List<Long> {
    if (timer || recurrence.once) return emptyList()
    return generateSequence(this) { it.nextInSeries(now, zone) }
        .drop(1).take(3).map { it.eventAt }.toList()
}

internal data class Draft(
    val title: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val advanceMinutes: Long = 0,
    val checkMorning: Boolean = false,
    val recurrence: Recurrence = Recurrence.ONCE,
    val anchorDate: LocalDate? = null,
    val alerts: List<AlertRule> = emptyList()
)

internal object TimerScale {
    val defaults = listOf(5, 10, 15, 30, 60, 120)
    private val units = listOf(1, 5, 15, 30, 60, 180, 360, 720, 1440, 10080, 40320)

    fun stops(range: IntRange, positions: Int): List<Int> {
        require(range.first >= 0 && !range.isEmpty() && positions >= 2)
        val span = range.last.toLong() - range.first
        if (span < positions) return range.toList()
        val coarse = units.firstOrNull { it >= 2.5 * span / (positions - 1) }
            ?: maxOf(units.last(), (span / (positions - 1) + 1).toInt())
        val stops = sortedSetOf(range.first, range.last)
        fun firstTick(left: Int, step: Int) = (left.toLong() / step + 1) * step
        for (tick in firstTick(range.first, coarse) until range.last.toLong() step coarse.toLong()) {
            if (stops.size < positions) stops.add(tick.toInt())
        }
        // Refine short durations first. Whole subdivisions keep transitions on clock boundaries.
        while (stops.size < positions) {
            val gaps = stops.zipWithNext().filter { (left, right) -> right - left > 1 }
                .sortedByDescending { (left, right) -> (right - left) / (5.0 + left - range.first) }
            val remaining = positions - stops.size
            for ((index, gap) in gaps.withIndex()) {
                val (left, right) = gap
                val step = units.last { it <= coarse && firstTick(left, it) < right }
                val first = firstTick(left, step)
                val count = (right - 1 - first) / step + 1
                if (count <= remaining) {
                    for (tick in first until right.toLong() step step.toLong()) stops.add(tick.toInt())
                    break
                }
                if (index == gaps.lastIndex) stops.add(first.toInt())
            }
        }
        return stops.toList()
    }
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
