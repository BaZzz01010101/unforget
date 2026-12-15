package io.github.bazzz01010101.unforget

import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime

internal interface VoiceParser {
    fun timerMinutes(input: String): Int?

    fun parse(input: String, now: ZonedDateTime, defaultTime: LocalTime?, waking: DayWindow = DayWindow.WAKING): Draft
}

/**
 * What a phrase says about repeating. [ranges] are the parts of the phrase that said it.
 * With [rule] ONCE, [dayOfMonth] alone schedules one event on the next matching date.
 */
internal data class SpokenRepeat(
    val rule: Recurrence,
    val ranges: List<IntRange>,
    val anchor: LocalDate? = null,
    val period: String = "",
    val dayOfMonth: Int? = null
)

internal data class SpokenInterval(val months: Long = 0, val weeks: Long = 0, val days: Long = 0, val minutes: Long = 0) {
    fun shift(base: ZonedDateTime, direction: Int): ZonedDateTime = base
        .plusMonths(direction * months).plusWeeks(direction * weeks)
        .plusDays(direction * days).plusMinutes(direction * minutes)
}

/**
 * The anchor of a monthly repeat on [day]. Every month: January, which has every day.
 * Every N months: the first coming month that has the day, so the count starts there.
 */
internal fun monthAnchor(day: Int, rule: Recurrence, today: LocalDate): LocalDate {
    if (rule.interval == 1) return LocalDate.of(today.year, 1, day)
    return generateSequence(YearMonth.from(today)) { it.plusMonths(1) }
        .filter { day <= it.lengthOfMonth() }.map { it.atDay(day) }.first { it >= today }
}

internal fun calendar(day: Int, month: Int, year: Int?, today: LocalDate): LocalDate? {
    val years = year?.let(::listOf) ?: (today.year..today.year + 4).toList()
    return years.firstNotNullOfOrNull { candidate ->
        try {
            LocalDate.of(candidate, month, day).takeIf { year != null || !it.isBefore(today) }
        } catch (_: DateTimeException) {
            null
        }
    }
}

/** Resolve spoken fields using the same calendar and alert rules for every language. */
internal fun resolveDraft(
    title: String, date: LocalDate?, time: LocalTime?, now: ZonedDateTime,
    repeat: SpokenRepeat?, warning: SpokenInterval?, explicitMorning: Boolean
): Draft {
    val today = now.toLocalDate()
    val rule = repeat?.rule
    if (rule != null && rule.intraday) {
        // A named hour is one of the times, and the hours stretch to take it in.
        // Without one the times count from the start of the hours.
        var window = rule
        if (time != null) {
            val hours = DayWindow.of(rule.from, rule.until)
            val stretched = hours.including(time)
            if (stretched != hours) window = rule.copy(from = stretched.from, until = stretched.until)
        }
        val first = window.firstAt((date ?: today).atTime(time ?: window.from ?: LocalTime.MIDNIGHT), now)
        val advanceMinutes = warning?.let { Duration.between(it.shift(first, -1), first).toMinutes() } ?: 0L
        return Draft(title, first.toLocalDate(), first.toLocalTime(), advanceMinutes, false,
            window, first.toLocalDate())
    }
    var anchor = repeat?.anchor ?: date ?: today
    // An interval of several weeks starts with the first eligible week.
    if (date == null && rule?.frequency == Frequency.WEEKS && rule.interval > 1 && rule.weekdays.isNotEmpty()) {
        val available = rule.weekdays.any { day ->
            day > today.dayOfWeek || day == today.dayOfWeek &&
                (time == null || today.atTime(time).atZone(now.zone).isAfter(now))
        }
        if (!available) anchor = today.plusWeeks(1)
    }
    var first = repeat?.rule?.onOrAfter(date ?: today, anchor) ?: date
    if (repeat != null && first == today && time != null && !today.atTime(time).atZone(now.zone).isAfter(now)) {
        first = repeat.rule.onOrAfter(today.plusDays(1), anchor)
    }
    val event = (first ?: today).atTime(time ?: now.toLocalTime()).atZone(now.zone)
    val advanceMinutes = warning?.let { Duration.between(it.shift(event, -1), event).toMinutes() } ?: 0L
    val checkMorning = time != null && time > LocalTime.MIDNIGHT && time <= LocalTime.of(8, 0) &&
        !explicitMorning
    return Draft(title, first, time, advanceMinutes, checkMorning,
        repeat?.rule ?: Recurrence.ONCE, if (repeat != null) anchor else null)
}

internal fun parserFor(languageTag: String): VoiceParser =
    if (languageTag.substringBefore('-') == "ru") RussianVoiceParser else EnglishVoiceParser
