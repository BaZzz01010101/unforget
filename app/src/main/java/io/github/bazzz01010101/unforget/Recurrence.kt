package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal enum class Frequency { ONCE, MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS }

/** Which day of the month a monthly repeat falls on. */
internal enum class MonthRule(val label: Int) {
    DATE(R.string.day_of_month), WEEKDAY(R.string.monthly_weekday),
    FIRST_WEEKDAY(R.string.first_weekday), SECOND_WEEKDAY(R.string.second_weekday),
    LAST(R.string.last_day), PENULTIMATE(R.string.penultimate),
    LAST_WORKDAY(R.string.last_workday), PENULTIMATE_WORKDAY(R.string.penultimate_workday),
    LAST_TWO(R.string.last_two), LAST_TWO_WORKDAYS(R.string.last_two_workdays)
}

/**
 * When an event repeats.
 *
 * Date rules keep the series' time of day and count [interval] from the series anchor:
 * every N days, every N weeks on [weekdays] (empty: the anchor's weekday), every N months by [monthRule],
 * every N years on the anchor's date.
 *
 * [Frequency.MINUTES] and [Frequency.HOURS] repeat inside a daily window from [from] (midnight when null) to
 * [until] (midnight when null), on [weekdays] (empty: every day). Both ends are included, except that a window to
 * midnight ends with its own day. An [until] at or before [from] is the next day: 09:00–01:00 runs past midnight,
 * and its times after midnight belong to the day the window opened. The times fall on a grid through the anchor's time: every 3 hours from 13:00 within 09:00–22:00 is
 * 10:00, 13:00, 16:00, 19:00 and 22:00.
 *
 * [MonthRule.WEEKDAY] uses the single day in [weekdays] and [week]: 1 to 4, or -1 for the last one.
 */
internal data class Recurrence(
    val frequency: Frequency = Frequency.ONCE,
    val interval: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val monthRule: MonthRule = MonthRule.DATE,
    val week: Int = 0,
    val from: LocalTime? = null,
    val until: LocalTime? = null
) {
    val once get() = frequency == Frequency.ONCE
    val intraday get() = frequency == Frequency.MINUTES || frequency == Frequency.HOURS
    val stepMinutes: Long get() = interval.toLong() * if (frequency == Frequency.HOURS) 60 else 1

    fun runsOn(day: LocalDate) = weekdays.isEmpty() || day.dayOfWeek in weekdays

    /** The first day on or after [start] with an occurrence; [anchor] is the day the series started. */
    fun onOrAfter(start: LocalDate, anchor: LocalDate): LocalDate = when (frequency) {
        Frequency.ONCE -> start
        Frequency.MINUTES, Frequency.HOURS -> generateSequence(start) { it.plusDays(1) }.first(::runsOn)
        Frequency.DAYS -> {
            val offset = Math.floorMod(ChronoUnit.DAYS.between(anchor, start), interval.toLong())
            if (offset == 0L) start else start.plusDays(interval - offset)
        }
        Frequency.WEEKS -> {
            val days = weekdays.ifEmpty { setOf(anchor.dayOfWeek) }
            val anchorWeek = anchor.with(DayOfWeek.MONDAY)
            generateSequence(start) { it.plusDays(1) }.first { day ->
                day.dayOfWeek in days &&
                    Math.floorMod(ChronoUnit.WEEKS.between(anchorWeek, day.with(DayOfWeek.MONDAY)), interval.toLong()) == 0L
            }
        }
        Frequency.MONTHS -> {
            val first = YearMonth.from(anchor)
            generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.firstNotNullOf { month ->
                monthly(month, anchor, start).takeIf {
                    Math.floorMod(ChronoUnit.MONTHS.between(first, month), interval.toLong()) == 0L && it >= start
                }
            }
        }
        Frequency.YEARS -> {
            var year = start.year
            while (Math.floorMod(year - anchor.year, interval) != 0 || anchor.withYear(year) < start) year++
            anchor.withYear(year)
        }
    }

    /**
     * Where a series that starts at [start] first occurs: date rules keep the time of [start] and may land in the past;
     * repeats within a day take the first time from [start] on that is not before [now].
     */
    fun firstAt(start: LocalDateTime, now: ZonedDateTime): ZonedDateTime {
        if (!intraday) {
            val day = onOrAfter(start.toLocalDate(), start.toLocalDate())
            return day.atTime(start.toLocalTime()).atZone(now.zone)
        }
        // In a spring gap start at the first valid clock reading, not an hour past the requested start.
        val gapEnd = now.zone.rules.getTransition(start)?.takeIf { it.isGap }?.dateTimeAfter
        val opening = (gapEnd ?: start).atZone(now.zone).minusSeconds(1)
        return next(if (opening.isAfter(now)) opening else now, start)
    }

    /** The first occurrence strictly after [after]; [anchor] is when the series started. */
    fun next(after: ZonedDateTime, anchor: LocalDateTime): ZonedDateTime {
        if (!intraday) {
            val date = onOrAfter(after.toLocalDate(), anchor.toLocalDate())
            val event = date.atTime(anchor.toLocalTime()).atZone(after.zone)
            if (event.isAfter(after)) return event
            return onOrAfter(date.plusDays(1), anchor.toLocalDate()).atTime(anchor.toLocalTime()).atZone(after.zone)
        }
        // Minutes from the midnight the window opens after; the end may be past the next midnight.
        // A window to midnight runs to the end of its day, without the next day's 00:00.
        val step = stepMinutes.toInt()
        val hours = DayWindow.of(from, until)
        val close = if (hours.end == DAY_MINUTES) DAY_MINUTES - 1 else hours.end
        // A saved first occurrence after midnight belongs to the previous opening day.
        val clockMinute = anchor.toLocalTime().toSecondOfDay() / 60
        val phase = if (hours.end > DAY_MINUTES && clockMinute <= hours.end - DAY_MINUTES)
            clockMinute + DAY_MINUTES else clockMinute
        // A window narrower than a step still gets its opening time.
        val first = (hours.start + Math.floorMod(phase - hours.start, step)).takeIf { it <= close } ?: hours.start
        // The window of the day before may still be open after midnight.
        var day = after.toLocalDate().minusDays(1)
        // A spring gap can swallow a whole weekly window. Keep looking on allowed days.
        while (true) {
            if (runsOn(day)) {
                for (minute in first..close step step) {
                    val slot = day.atStartOfDay().plusMinutes(minute.toLong())
                    val candidate = slot.atZone(after.zone)
                    if (candidate.isAfter(after) && candidate.toLocalDateTime() == slot) return candidate
                }
            }
            day = day.plusDays(1)
        }
    }

    private fun monthly(month: YearMonth, anchor: LocalDate, start: LocalDate): LocalDate {
        val end = month.atEndOfMonth()
        return when (monthRule) {
            MonthRule.DATE -> month.atDay(minOf(anchor.dayOfMonth, month.lengthOfMonth()))
            MonthRule.WEEKDAY -> {
                val day = weekdays.firstOrNull() ?: anchor.dayOfWeek
                month.atDay(1).with(if (week < 0) TemporalAdjusters.lastInMonth(day)
                    else TemporalAdjusters.dayOfWeekInMonth(week.coerceIn(1, 4), day))
            }
            MonthRule.FIRST_WEEKDAY, MonthRule.SECOND_WEEKDAY -> {
                val weekdays = generateSequence(month.atDay(1)) { it.plusDays(1) }.filter { it.dayOfWeek in WORKWEEK }
                weekdays.elementAt(if (monthRule == MonthRule.FIRST_WEEKDAY) 0 else 1)
            }
            MonthRule.LAST -> end
            MonthRule.PENULTIMATE -> end.minusDays(1)
            MonthRule.LAST_WORKDAY -> end.previousWorkdayOrSame()
            MonthRule.PENULTIMATE_WORKDAY -> end.previousWorkdayOrSame().minusDays(1).previousWorkdayOrSame()
            MonthRule.LAST_TWO, MonthRule.LAST_TWO_WORKDAYS -> {
                val last = if (monthRule == MonthRule.LAST_TWO) end else end.previousWorkdayOrSame()
                val prior = if (monthRule == MonthRule.LAST_TWO) end.minusDays(1) else last.minusDays(1).previousWorkdayOrSame()
                if (prior < start) last else prior
            }
        }
    }

    private fun LocalDate.previousWorkdayOrSame() = when (dayOfWeek) {
        DayOfWeek.SATURDAY -> minusDays(1)
        DayOfWeek.SUNDAY -> minusDays(2)
        else -> this
    }

    /** Problems that keep this rule from being saved, as a short sentence; null when the rule is fine. */
    fun problem(): Int? = when {
        interval !in intervals(frequency) -> R.string.interval_range
        frequency == Frequency.MONTHS && monthRule == MonthRule.WEEKDAY && (weekdays.size != 1 || week !in setOf(-1, 1, 2, 3, 4)) ->
            R.string.monthly_weekday
        else -> null
    }

    /** The stored form: the old names for the old rules, so earlier versions and backups still read them. */
    fun encode(): String = LEGACY.entries.firstOrNull { it.value == this }?.key ?: buildString {
        append(frequency.name).append(':').append(interval)
        if (weekdays.isNotEmpty()) append(";days=").append(weekdays.sorted().joinToString(",") { it.value.toString() })
        if (monthRule != MonthRule.DATE) append(";month=").append(monthRule.name)
        if (week != 0) append(";week=").append(week)
        from?.let { append(";from=").append(it) }
        until?.let { append(";until=").append(it) }
    }

    companion object {
        const val DAY_MINUTES = 24 * 60
        val WORKWEEK = DayOfWeek.entries.take(5).toSet()
        val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        val ONCE = Recurrence()
        val DAILY = Recurrence(Frequency.DAYS)
        val WEEKDAYS = Recurrence(Frequency.WEEKS, weekdays = WORKWEEK)
        val WEEKLY = Recurrence(Frequency.WEEKS)
        val MONTHLY = Recurrence(Frequency.MONTHS)
        val YEARLY = Recurrence(Frequency.YEARS)
        val LAST = Recurrence(Frequency.MONTHS, monthRule = MonthRule.LAST)
        val PENULTIMATE = Recurrence(Frequency.MONTHS, monthRule = MonthRule.PENULTIMATE)
        val LAST_WORKDAY = Recurrence(Frequency.MONTHS, monthRule = MonthRule.LAST_WORKDAY)
        val PENULTIMATE_WORKDAY = Recurrence(Frequency.MONTHS, monthRule = MonthRule.PENULTIMATE_WORKDAY)
        val LAST_TWO = Recurrence(Frequency.MONTHS, monthRule = MonthRule.LAST_TWO)
        val LAST_TWO_WORKDAYS = Recurrence(Frequency.MONTHS, monthRule = MonthRule.LAST_TWO_WORKDAYS)

        private val LEGACY = mapOf("ONCE" to ONCE, "DAILY" to DAILY, "WEEKDAYS" to WEEKDAYS, "WEEKLY" to WEEKLY,
            "MONTHLY" to MONTHLY, "YEARLY" to YEARLY, "LAST" to LAST, "PENULTIMATE" to PENULTIMATE,
            "LAST_WORKDAY" to LAST_WORKDAY, "PENULTIMATE_WORKDAY" to PENULTIMATE_WORKDAY,
            "LAST_TWO" to LAST_TWO, "LAST_TWO_WORKDAYS" to LAST_TWO_WORKDAYS)
        /** The names earlier versions stored. */
        val LEGACY_NAMES: Set<String> get() = LEGACY.keys

        /** The counts the interval slider stops at; others can be typed in. */
        fun intervalStops(frequency: Frequency): List<Int> = when (frequency) {
            Frequency.ONCE -> listOf(1)
            Frequency.MINUTES -> (5..60 step 5) + listOf(75, 90, 105, 120, 150, 180, 240, 360, 480, 720)
            Frequency.HOURS -> (1..12).toList()
            Frequency.DAYS -> (1..30).toList() + (35..365 step 5)
            Frequency.WEEKS -> (1..8) + listOf(10, 12, 13, 16, 20, 26, 52)
            Frequency.MONTHS -> (1..12) + listOf(18, 24)
            Frequency.YEARS -> (1..10).toList()
        }

        fun intervals(frequency: Frequency): IntRange = when (frequency) {
            Frequency.ONCE -> 1..1
            Frequency.MINUTES -> 5..720
            Frequency.HOURS -> 1..12
            Frequency.DAYS -> 1..365
            Frequency.WEEKS -> 1..52
            Frequency.MONTHS -> 1..24
            Frequency.YEARS -> 1..10
        }

        /** The rule stored as [key], or null when it is not a valid rule. */
        fun parse(key: String): Recurrence? {
            LEGACY[key]?.let { return it }
            return try {
                val parts = key.split(';')
                val (name, count) = parts.first().split(':').also { require(it.size == 2) }
                var rule = Recurrence(Frequency.valueOf(name), count.toInt())
                for (part in parts.drop(1)) {
                    val (field, value) = part.split('=').also { require(it.size == 2) }
                    rule = when (field) {
                        "days" -> rule.copy(weekdays = value.split(',').map { DayOfWeek.of(it.toInt()) }.toSet())
                        "month" -> rule.copy(monthRule = MonthRule.valueOf(value))
                        "week" -> rule.copy(week = value.toInt().also { require(it in -1..4 && it != 0) })
                        "from" -> rule.copy(from = LocalTime.parse(value))
                        "until" -> rule.copy(until = LocalTime.parse(value))
                        else -> throw IllegalArgumentException(field)
                    }
                }
                rule.takeIf { !it.once && it.problem() == null }
            } catch (_: RuntimeException) {
                null
            }
        }

        fun decode(key: String?) = key?.let(::parse) ?: ONCE

    }
}

/**
 * Hours of a day as minutes from the midnight they open after, [start] to [end]. The end may pass the next
 * midnight: 09:00–01:00 is 540 to 1500. Repeats within a day run inside such a window: by default the waking
 * hours, 09:00–22:00.
 *
 * On screen the day runs from [ORIGIN] to [ORIGIN] the next morning, so a window that ends after midnight fits.
 */
internal data class DayWindow(val start: Int, val end: Int) {
    init {
        require(start in 0 until DAY && end in start + 1..start + DAY)
    }

    val from: LocalTime get() = time(start)
    /** Where the window closes; null at midnight, the end of the day, as earlier versions stored it. */
    val until: LocalTime? get() = if (end == DAY) null else time(end)
    /** "09:00–22:00", "09:00–24:00", "21:00–02:00". */
    val label: String get() = "${clock(start)}–${clock(end)}"

    // Keep the usual 04:00 scale unless its boundary would split a dictated window.
    val sliderOrigin: Int get() = when {
        fitted == this -> ORIGIN
        end <= DAY -> 0
        else -> minOf(start, ((end - DAY + 59) / 60) * 60)
    }

    fun rangeOn(origin: Int): IntRange {
        val shift = if (start < origin) DAY else 0
        return start + shift..end + shift
    }

    /** The window on the scale from [ORIGIN] to [ORIGIN] the next day; one that does not fit there is cut. */
    val onScale: IntRange get() {
        val shift = if (start < ORIGIN) DAY else 0
        return when {
            end + shift <= ORIGIN + DAY -> start + shift..end + shift
            end - start >= DAY -> ORIGIN..ORIGIN + DAY
            start < ORIGIN -> ORIGIN..end
            else -> start..ORIGIN + DAY
        }
    }

    /** The window as the scale can show it. */
    val fitted: DayWindow get() = onScale.let { fromScale(it.first, it.last) }

    /** The window stretched to take in [time]: an earlier time on the scale moves the start, a later one the end. */
    fun including(time: LocalTime): DayWindow {
        val range = onScale
        val at = scaled(time)
        return when {
            at < range.first -> fromScale(at, range.last)
            at > range.last -> fromScale(range.first, at)
            else -> this
        }
    }

    companion object {
        const val STEP = 15
        /** Where the scale starts: few people get up before 04:00 or stay up past it. */
        const val ORIGIN = 4 * 60
        private const val DAY = Recurrence.DAY_MINUTES
        val WAKING = DayWindow(9 * 60, 22 * 60)

        /** From [from] to [until], each midnight when null; an end at or before the start is the next day. */
        fun of(from: LocalTime?, until: LocalTime?): DayWindow {
            val start = minutes(from ?: LocalTime.MIDNIGHT)
            val end = until?.let(::minutes)?.let { if (it <= start) it + DAY else it } ?: DAY
            return DayWindow(start, end)
        }

        /** Where [time] is on the scale: times before [ORIGIN] are the night after the day. */
        fun scaled(time: LocalTime): Int = minutes(time).let { if (it < ORIGIN) it + DAY else it }

        /** The window between two places on the scale. */
        fun fromScale(first: Int, last: Int) =
            if (first >= DAY) DayWindow(first - DAY, last - DAY) else DayWindow(first, last)

        /** "09:00"; 1440 is "24:00", and later minutes are the next day's. */
        fun clock(minutes: Int): String =
            if (minutes == DAY) "24:00" else (minutes % DAY).let { "%02d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }

        private fun minutes(time: LocalTime) = time.toSecondOfDay() / 60
        private fun time(minutes: Int) = LocalTime.of(minutes % DAY / 60, minutes % 60)
    }
}
