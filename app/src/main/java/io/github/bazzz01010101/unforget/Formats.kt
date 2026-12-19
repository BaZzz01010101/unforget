package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val android.content.Context.formats get() = ReminderText(this)

internal class ReminderText(private val context: android.content.Context,
                            private val use24: Boolean = android.text.format.DateFormat.is24HourFormat(context)) {
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun datePattern(skeleton: String) = DateTimeFormatter.ofPattern(
        android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    private val locale = context.resources.configuration.locales[0]
    val clock = DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", locale)
    private val historyDay by lazy { datePattern("yMMMd") }
    private val alertDate by lazy { datePattern("MMMd") }
    private val longDay by lazy { datePattern("EMMMMd") }
    private val longDayWithYear by lazy { datePattern("yEMMMMd") }
    private val shortDay by lazy { datePattern("EMMMd") }
    private val shortDayWithYear by lazy { datePattern("yEMMMd") }

    // Strip the month abbreviation's dot, preserving the year suffix and other punctuation.
    private val monthDot = Regex("""(?<=\p{L}{3})\.""")
    private fun DateTimeFormatter.dateText(day: LocalDate): String {
        val value = format(day)
        return if (locale.language == "ru") value.replace(monthDot, "") else value
    }

    fun historyTime(at: java.time.ZonedDateTime) =
        historyDay.dateText(at.toLocalDate()) + ", " + clock.format(at).replace(' ', '\u00a0')

    fun heading(today: LocalDate): String = shortDay.dateText(today).replaceFirstChar { it.titlecase(locale) }

    fun section(day: LocalDate, today: LocalDate): String = when {
        day < today -> text(R.string.earlier)
        day == today -> text(R.string.today)
        day == today.plusDays(1) -> text(R.string.tomorrow)
        day <= today.plusDays((7 - today.dayOfWeek.value).toLong()) -> text(R.string.this_week)
        day.year == today.year && day.month == today.month ->
            day.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale)
                .replaceFirstChar { it.titlecase(locale) }
        else -> day.year.toString()
    }

    fun eventDay(date: LocalDate) = day(date, longDay, longDayWithYear).replaceFirstChar { it.titlecase(locale) }

    fun beforeEvent(minutes: Long) = text(R.string.before_event, duration(minutes))
    fun atEvent() = text(R.string.at_event)

    fun dateTime(millis: Long): String {
        val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        return text(R.string.date_at_time, day(time.toLocalDate(), longDay, longDayWithYear), clock.format(time))
    }

    /** A compact picker date such as tomorrow or Fri, Dec 12. */
    fun date(date: LocalDate) = day(date, shortDay, shortDayWithYear)

    private fun day(date: LocalDate, sameYear: DateTimeFormatter, otherYear: DateTimeFormatter): String {
        val today = LocalDate.now()
        return when (date) {
            today -> text(R.string.today).lowercase(locale)
            today.plusDays(1) -> text(R.string.tomorrow).lowercase(locale)
            else -> (if (date.year == today.year) sameYear else otherYear).dateText(date)
        }
    }

    /**
     * Time left until a signal: seconds below one minute, then minutes rounded to the nearest whole
     * minute (90 s → 2 min, 89 s → 1 min). Only show a countdown for the next 24 hours.
     */
    fun countdown(millis: Long): String? = when {
        millis <= 0 || millis >= 86_400_000 -> null
        millis < 60_000 -> text(R.string.seconds_short, Formats.secondsLeft(millis))
        millis >= 86_370_000 -> "24 ${text(R.string.hour_short)}"
        else -> duration((millis + 30_000) / 60_000)
    }

    fun alertHeading(reminder: Reminder, now: Long = System.currentTimeMillis()): String? {
        val delta = reminder.eventAt - now
        if (reminder.timer || kotlin.math.abs(delta) < 60_000) return null
        if (delta < 0) return text(R.string.time_ago, duration((-delta + 30_000) / 60_000))
        val zone = ZoneId.systemDefault()
        val days = (Instant.ofEpochMilli(reminder.eventAt).atZone(zone).toLocalDate().toEpochDay() -
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()).toInt()
        return when {
            days == 0 || delta < 3_600_000 -> text(R.string.event_countdown, duration((delta + 30_000) / 60_000))
            days == 1 -> text(R.string.tomorrow)
            days == 2 -> text(R.string.day_after_next)
            else -> text(R.string.event_countdown, context.resources.getQuantityString(R.plurals.days, days, days))
        }
    }

    fun nextPlanned(reminder: Reminder) = reminder.followingAlert?.let { text(R.string.next_planned, dateTime(it)) }

    fun listCountdown(untilEvent: Long, untilSignal: Long, timer: Boolean): String? {
        if (!timer && untilEvent > 0) {
            return countdown(untilEvent)?.let { text(R.string.event_countdown, it) }
        }
        if (untilSignal <= 0) return if (timer) text(R.string.timer_due) else null
        val interval = countdown(untilSignal) ?: duration((untilSignal + 30_000) / 60_000)
        return text(R.string.signal_countdown, interval)
    }

    fun alertLabels(reminder: Reminder): List<AlertLabel> {
        if (reminder.timer) return emptyList()
        val times = (listOf(reminder.nextAlertAt) + reminder.deadlines().drop(reminder.alertIndex + 1)).distinct().sorted()
        if (times.singleOrNull() == reminder.eventAt) return emptyList()
        val zone = ZoneId.systemDefault()
        val previousDay = Instant.ofEpochMilli(reminder.eventAt).atZone(zone).toLocalDate().minusDays(1)
        return times.mapIndexed { index, time ->
            val delta = time - reminder.eventAt
            if (delta < -3 * 3_600_000L) {
                val at = Instant.ofEpochMilli(time).atZone(zone)
                val day = at.toLocalDate()
                val hour = clock.format(at)
                val label = if (day == previousDay) text(R.string.eve_at, hour)
                    else text(R.string.date_at_time, alertDate.dateText(day), hour)
                val sameDay = index > 0 && Instant.ofEpochMilli(times[index - 1]).atZone(zone).toLocalDate() == day
                if (sameDay) AlertLabel(hour, label) else AlertLabel(label, label, "${alertDate.dateText(day)} $hour")
            } else {
                val offset = alertOffset(delta)
                if (offset != null) AlertLabel(offset.first, offset.second)
                else AlertLabel(clock.format(Instant.ofEpochMilli(time).atZone(zone)), text(R.string.at_event))
            }
        }
    }

    /** The next signal can cross the event time after a snooze. */
    fun alertOffset(delta: Long): Pair<String, String>? {
        if (delta == 0L) return null
        val millis = kotlin.math.abs(delta)
        val minutes = (millis + 30_000) / 60_000
        val spoken = if (millis < 60_000) text(R.string.seconds_short, Formats.secondsLeft(millis))
            else duration(minutes)
        val compact = spoken.replace(text(R.string.minute_short), text(R.string.offset_minute))
            .replace(Regex("""(?<=\d) """), "").replace(' ', '\u00a0')
        val sign = if (delta < 0) "−" else "+"
        return (sign + compact) to text(if (delta < 0) R.string.offset_before else R.string.offset_after, spoken)
    }

    fun durationParts(minutes: Int): Pair<String, String> = when {
        minutes < 60 -> {
            val text = minutes.toString()
            text.dropLast(1) to "${text.last()} ${text(R.string.minute_short)}"
        }
        minutes < 1440 -> "${minutes / 60} ${text(R.string.hour_short)} " to "${(minutes % 60).toString().padStart(2, '0')} ${text(R.string.minute_short)}"
        else -> "${minutes / 1440} ${text(R.string.day_short)} " to "${(minutes / 60 % 24).toString().padStart(2, '0')} ${text(R.string.hour_short)}"
    }

    fun title(reminder: Reminder): String = reminder.generatedTimerMinutes?.let {
        text(R.string.timer_title, duration(it.toLong()))
    } ?: reminder.title

    fun duration(minutes: Long): String {
        if (minutes == 0L) return text(R.string.at_event)
        if (minutes < 60) return "$minutes ${text(R.string.minute_short)}"
        if (minutes >= 1440) {
            val parts = mutableListOf("${minutes / 1440} ${text(R.string.day_short)}")
            if (minutes / 60 % 24 != 0L) parts.add("${minutes / 60 % 24} ${text(R.string.hour_short)}")
            if (minutes % 60 != 0L) parts.add("${minutes % 60} ${text(R.string.minute_short)}")
            return parts.joinToString(" ")
        }
        val hours = minutes / 60
        val remainder = minutes % 60
        return if (remainder == 0L) "$hours ${text(R.string.hour_short)}" else "$hours ${text(R.string.hour_short)} $remainder ${text(R.string.minute_short)}"
    }

    fun window(value: DayWindow): String = "${boundary(value.start)}–${boundary(value.end)}"

    fun boundary(minutes: Int) = if (use24 || minutes == Recurrence.DAY_MINUTES) DayWindow.clock(minutes)
        else java.time.LocalTime.ofSecondOfDay(minutes % 1440 * 60L).format(clock)

    fun shortName(day: java.time.DayOfWeek) = context.resources.getStringArray(R.array.short_days)[day.value - 1]

    fun nthWeekday(week: Int, day: java.time.DayOfWeek): String {
        val ordinal = if (week == -1) 4 else week - 1
        return context.resources.getStringArray(R.array.ordinals)[ordinal * 7 + day.value - 1]
    }

    fun every(rule: Recurrence): String {
        val frequency = rule.frequency
        if (rule.interval == 1 || rule.once) return text(when (frequency) {
            Frequency.ONCE -> R.string.once
            Frequency.MINUTES -> R.string.minutely
            Frequency.HOURS -> R.string.hourly
            Frequency.DAYS -> R.string.daily
            Frequency.WEEKS -> R.string.weekly
            Frequency.MONTHS -> R.string.monthly
            Frequency.YEARS -> R.string.yearly
        })
        val unit = when (frequency) {
            Frequency.MINUTES -> R.plurals.minutes
            Frequency.HOURS -> R.plurals.hours
            Frequency.DAYS -> R.plurals.days
            Frequency.WEEKS -> R.plurals.weeks
            Frequency.MONTHS -> R.plurals.months
            Frequency.YEARS -> R.plurals.years
            Frequency.ONCE -> return text(R.string.once)
        }
        return text(R.string.repeat_count, context.resources.getQuantityString(unit, rule.interval, rule.interval))
    }

    fun recurrence(rule: Recurrence): String = with(rule) {
        val days = when {
            weekdays.isEmpty() || weekdays.size == 7 -> null
            weekdays == Recurrence.WORKWEEK -> text(R.string.weekdays)
            weekdays == Recurrence.WEEKEND -> text(R.string.weekends)
            else -> weekdays.sorted().joinToString(", ") { shortName(it) }
        }
        val period = every(this)
        when (frequency) {
            Frequency.MINUTES, Frequency.HOURS -> listOfNotNull(period,
                if (from != null || until != null) window(DayWindow.of(from, until)) else null,
                days?.lowercase(locale)).joinToString(" · ")
            Frequency.WEEKS -> if (interval == 1 && (weekdays == Recurrence.WORKWEEK || weekdays == Recurrence.WEEKEND))
                requireNotNull(days) else listOfNotNull(period, days).joinToString(" · ")
            Frequency.MONTHS -> when (monthRule) {
                MonthRule.DATE -> period
                MonthRule.WEEKDAY -> "$period · ${nthWeekday(week, weekdays.firstOrNull() ?: java.time.DayOfWeek.MONDAY)}"
                else -> text(monthRule.label).let { if (interval == 1) it else "$period · ${it.lowercase(locale)}" }
            }
            else -> period
        }
    }
}

internal object Formats {
    /** Titles start with a capital letter: speech recognition hands them over in lower case. «iPhone» stays as it is. */
    fun title(text: String): String {
        val first = text.firstOrNull() ?: return text
        if (!first.isLowerCase() || text.getOrNull(1)?.isUpperCase() == true) return text
        return text.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    fun secondsLeft(millis: Long): Long = ((millis + 999) / 1000).coerceIn(1, 59)
}
