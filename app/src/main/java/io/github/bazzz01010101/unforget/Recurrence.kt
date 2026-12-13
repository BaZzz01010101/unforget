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
internal enum class MonthRule(val label: String) {
    DATE("Число месяца"), WEEKDAY("День недели"),
    LAST("Последний день месяца"), PENULTIMATE("Предпоследний день месяца"),
    LAST_WORKDAY("Последний рабочий день месяца"), PENULTIMATE_WORKDAY("Предпоследний рабочий день месяца"),
    LAST_TWO("Последние два дня месяца"), LAST_TWO_WORKDAYS("Последние два рабочих дня месяца")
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
        val opening = start.atZone(now.zone).minusSeconds(1)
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
        repeat(9) {
            if (runsOn(day)) {
                for (minute in first..close step step) {
                    val candidate = day.atStartOfDay().plusMinutes(minute.toLong()).atZone(after.zone)
                    if (candidate.isAfter(after)) return candidate
                }
            }
            day = day.plusDays(1)
        }
        return after.plusMinutes(stepMinutes)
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

    /** Examples include daily, every other Monday and Friday, or hourly on weekdays from 09:00 to 18:00. */
    val label: String get() = when (frequency) {
        Frequency.ONCE -> "Один раз"
        Frequency.MINUTES, Frequency.HOURS -> listOfNotNull(every, window, dayList(weekdays)).joinToString(" · ")
        Frequency.DAYS, Frequency.YEARS -> every
        Frequency.WEEKS -> when {
            interval == 1 && weekdays == WORKWEEK -> "По будням"
            interval == 1 && weekdays == WEEKEND -> "По выходным"
            else -> listOfNotNull(every, dayList(weekdays)).joinToString(" · ")
        }
        Frequency.MONTHS -> when (monthRule) {
            MonthRule.DATE -> every
            MonthRule.WEEKDAY -> "$every · ${nthWeekday(week, weekdays.firstOrNull() ?: DayOfWeek.MONDAY)}"
            else -> if (interval == 1) monthRule.label else "$every · ${monthRule.label.lowercase()}"
        }
    }

    /** Short frequency label, such as hourly or every two weeks. */
    val every: String get() = if (interval == 1) when (frequency) {
        Frequency.ONCE -> "Один раз"
        Frequency.MINUTES -> "Каждую минуту"
        Frequency.HOURS -> "Каждый час"
        Frequency.DAYS -> "Каждый день"
        Frequency.WEEKS -> "Каждую неделю"
        Frequency.MONTHS -> "Каждый месяц"
        Frequency.YEARS -> "Каждый год"
    } else "Каждые " + when (frequency) {
        Frequency.ONCE -> interval.toString()
        Frequency.MINUTES -> Formats.count(interval, "минуту", "минуты", "минут")
        Frequency.HOURS -> Formats.count(interval, "час", "часа", "часов")
        Frequency.DAYS -> Formats.count(interval, "день", "дня", "дней")
        Frequency.WEEKS -> Formats.count(interval, "неделю", "недели", "недель")
        Frequency.MONTHS -> Formats.count(interval, "месяц", "месяца", "месяцев")
        Frequency.YEARS -> Formats.count(interval, "год", "года", "лет")
    }

    private val window: String? get() =
        if (from == null && until == null) null else DayWindow.of(from, until).label

    /** Problems that keep this rule from being saved, as a short sentence; null when the rule is fine. */
    fun problem(): String? = when {
        interval !in intervals(frequency) -> "Интервал: от ${intervals(frequency).first} до ${intervals(frequency).last}"
        frequency == Frequency.MONTHS && monthRule == MonthRule.WEEKDAY && (weekdays.size != 1 || week !in setOf(-1, 1, 2, 3, 4)) ->
            "Выбери день недели месяца"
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
        private val CLOCK = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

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
            Frequency.DAYS -> (1..10) + listOf(14, 15, 20, 21, 28, 30, 45, 60, 90, 120, 180, 365)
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

        private val shortDays = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
        fun shortName(day: DayOfWeek) = shortDays[day.value - 1]

        fun dayList(days: Set<DayOfWeek>): String? = when {
            days.isEmpty() || days.size == 7 -> null
            days == WORKWEEK -> "по будням"
            days == WEEKEND -> "по выходным"
            else -> days.sorted().joinToString(", ") { shortName(it) }
        }

        private val dayNames = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")
        private val feminine = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

        /** Weekday ordinals such as first Monday, last Friday or second Sunday. */
        fun nthWeekday(week: Int, day: DayOfWeek): String {
            val stem = when (week) { 1 -> "перв"; 2 -> "втор"; 3 -> "трет"; 4 -> "четвёрт"; else -> "последн" }
            val ending = when {
                day == DayOfWeek.SUNDAY -> when (week) { 2 -> "ое"; 3 -> "ье"; -1 -> "ее"; else -> "ое" }
                day in feminine -> when (week) { 3 -> "ья"; -1 -> "яя"; else -> "ая" }
                else -> when (week) { 2 -> "ой"; 3 -> "ий"; -1 -> "ий"; else -> "ый" }
            }
            return "$stem$ending ${dayNames[day.value - 1]}"
        }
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
            if (minutes == DAY) "24:00" else (minutes % DAY).let { "%02d:%02d".format(it / 60, it % 60) }

        private fun minutes(time: LocalTime) = time.toSecondOfDay() / 60
        private fun time(minutes: Int) = LocalTime.of(minutes % DAY / 60, minutes % 60)
    }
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

/**
 * Recognizes repeat details in any order, including frequency (every two hours or once a week),
 * days (Mondays and Fridays or weekdays), monthly dates (the 15th,
 * the first Monday or last day of the month) and the hourly window (9 am to 6 pm).
 * Each part is found anywhere in the phrase and cut out before the next one is looked for.
 */
internal object RepeatSpeech {
    private fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""")

    // Month ends.
    private const val endOfMonth = """(предпоследний|последний)\s+(рабочий\s+)?день"""
    private val lastPair = words("""(?:в\s+)?(?:последние\s+(?:два|2)\s+(рабочих\s+)?дня|(?:последний и предпоследний|предпоследний и последний)\s+(рабочий\s+)?день)\s+(?:каждого\s+)?месяца""")
    private val lastDays = listOf(
        words("""(?:(?:в|каждый)\s+)?$endOfMonth\s+(?:каждого\s+)?месяца"""),
        words("""(?:каждый месяц|ежемесячно)\s+(?:в\s+)?$endOfMonth""")
    )

    // Match weekday stems and their inflections in one-time and recurring expressions.
    private val stems = listOf("понедельник", "вторник", "сред", "четверг", "пятниц", "суббот", "воскресень")
    private const val single = "понедельник|вторник|среду|четверг|пятницу|субботу|воскресенье"
    private const val plural = "понедельникам|вторникам|средам|четвергам|пятницам|субботам|воскресеньям"
    private const val more = """(?:\s*,\s*(?:и\s+)?|\s+и\s+)(?:(?:по|во?|кажд(?:ый|ую|ое))\s+)?(?:$plural|$single)"""
    private val weeklyDays = words("""(?:по\s+(?:$plural)|кажд(?:ый|ую|ое)\s+(?:$single))(?:$more)*""")
    private val plainDays = words("""во?\s+(?:$single)(?:$more)*""")
    private val workdays = words("""по\s+будн(?:ям|им\s+дням)|кажд(?:ый\s+будний\s+день|ые\s+будние\s+дни)|по\s+рабочим\s+дням|каждый\s+рабочий\s+день|в\s+будн(?:и|ие\s+дни)""")
    private val weekends = words("""по\s+выходным(?:\s+дням)?|каждые\s+выходные(?:\s+дни)?""")

    // Nth weekday of the month.
    private const val ordinalWeek = """((?:перв|втор|трет|четверт|последн)(?:ый|ой|ий|ая|ую|ое|ье|ья|ью|ее|яя|юю)|[1-4](?:-?(?:й|я|ю|е|ый|ой|ий|ая|ую|ое))?)"""
    private val nthWeekday = words("""(?:(?:в|кажд(?:ый|ую|ое))\s+)?$ordinalWeek\s+($single)\s+(?:каждого\s+)?месяца""")
    private val nthWeekdayBare = words("""(?:в\s+)?$ordinalWeek\s+($single)""")

    // Day of the month.
    private val neuter = listOf("первое", "второе", "третье", "четвертое", "пятое", "шестое", "седьмое", "восьмое",
        "девятое", "десятое", "одиннадцатое", "двенадцатое", "тринадцатое", "четырнадцатое", "пятнадцатое",
        "шестнадцатое", "семнадцатое", "восемнадцатое", "девятнадцатое", "двадцатое")
    private val spokenNeuter = """(?:двадцать\s+(?:${neuter.take(9).joinToString("|")})|тридцать\s+первое|тридцатое|${neuter.joinToString("|")})"""
    private val dayNumber = """(\d{1,2}|${VoiceParser.spokenDay}|$spokenNeuter)"""
    private val everyDayOfMonth = words("""кажд(?:ое|ого)\s+$dayNumber(?:-?(?:го|е))?\s+(?:число|числа)(?:\s+(?:каждого\s+)?месяца)?""")
    // Keep deadlines such as before or after the 15th in the title.
    private val dayOfMonth = words("""(?<!(?:до|к|по|после|с|от)\s)$dayNumber(?:-?(?:го|е))?\s+(?:числа|число)(?:\s+месяца)?""")
    private val dayAfterMonthly = words("""(\d{1,2})-?го""")

    // How often.
    private val count = VoiceParser.countPattern
    private fun cueFor(units: String) =
        words("""(?:повтор(?:ять|яй)\s+)?(?:кажд(?:ый|ую|ое|ые)|раз\s+в)\s+(?:($count)\s+)?($units)(?!\s+рождени)""")
    private val hourCue = cueFor("""минут[уы]?|час(?:а|ов)?""")
    private val cue = cueFor("""день|дня|дней|сутки|суток|недел(?:ю|и|ь)|месяц(?:а|ев)?|год(?:а)?|лет""")
    // Repeating every two hours already implies every day.
    private val everyDay = words("""каждый\s+день|каждые\s+сутки|ежедневно""")
    private val halfCue = words("""(?:повтор(?:ять|яй)\s+)?кажд(?:ые|ый)\s+(полчаса|полтора\s+часа)""")
    private val genitiveCue = words("""кажд(?:ого|ой)\s+(недели|месяца|года)""")
    private val adverbCue = words("""(?:повтор(?:ять|яй)\s+)?(ежечасно|ежедневно|еженедельно|ежемесячно|ежегодно)""")
    private val dailyPart = listOf(
        words("""кажд(?:ое|ый|ую)\s+(утро|вечер|ночь)"""),
        words("""(?:каждый\s+день|ежедневно)\s+(утром|днем|вечером|ночью)""")
    )
    private val dayPeriods = mapOf("утро" to "утром", "вечер" to "вечером", "ночь" to "ночью")
    private val leftoverVerb = words("""повтор(?:ять|яй|ение|ом)""")

    // The window of an hourly repeat.
    // A bare inflected singular hour can mean one o'clock, as in until 1 am or from 1 pm.
    private val clockToken = """(\d{1,2}:\d{2}|${VoiceParser.countPattern}|полуночи|полудня|часу|часа(?=\s+(?:ночи|дня)))(?:\s+час(?:а|ов)?)?(?:\s+(утра|дня|вечера|ночи))?"""
    private val window = words("""(?:с|от)\s+$clockToken\s+(?:до|по)\s+$clockToken""")
    private val untilOnly = words("""до\s+(?:конца\s+дня|$clockToken)""")
    private val fromOnly = words("""(?:начиная\s+)?с\s+$clockToken""")

    /** [waking] fills in the hours of a repeat within a day where the phrase names none. */
    fun find(text: String, today: LocalDate, waking: DayWindow = DayWindow.WAKING): SpokenRepeat? {
        var phrase = text.map { it.lowercaseChar() }.joinToString("").replace('ё', 'е')
        val ranges = mutableListOf<IntRange>()
        fun take(pattern: Regex): MatchResult? = pattern.find(phrase)?.also {
            ranges += it.range
            phrase = phrase.replaceRange(it.range, " ".repeat(it.value.length))
        }

        var monthRule: MonthRule? = null
        take(lastPair)?.let {
            monthRule = if (it.groupValues.drop(1).any(String::isNotEmpty)) MonthRule.LAST_TWO_WORKDAYS else MonthRule.LAST_TWO
        }
        if (monthRule == null) lastDays.firstNotNullOfOrNull(::take)?.let {
            val last = it.groupValues[1] == "последний"
            monthRule = if (it.groupValues[2].isNotEmpty()) {
                if (last) MonthRule.LAST_WORKDAY else MonthRule.PENULTIMATE_WORKDAY
            } else if (last) MonthRule.LAST else MonthRule.PENULTIMATE
        }
        var nth: Pair<Int, DayOfWeek>? = if (monthRule == null) take(nthWeekday)?.let(::nthOf) else null
        var day: Int? = null
        var everyMonthDay = false
        if (monthRule == null && nth == null) {
            take(everyDayOfMonth)?.let {
                day = monthDay(it.groupValues[1])
                everyMonthDay = true
            } ?: take(dayOfMonth)?.let { day = monthDay(it.groupValues[1]) }
        }

        var frequency: Frequency? = null
        var interval = 1
        var period = ""
        dailyPart.firstNotNullOfOrNull(::take)?.let {
            frequency = Frequency.DAYS
            period = dayPeriods[it.groupValues[1]] ?: it.groupValues[1]
        }
        var days = when {
            take(workdays) != null -> Recurrence.WORKWEEK
            take(weekends) != null -> Recurrence.WEEKEND
            else -> take(weeklyDays)?.let(::daysOf).orEmpty()
        }
        if (frequency == null) {
            // Parse intraday repeats before the optional daily qualifier.
            val half = take(halfCue)
            val hourly = if (half == null) take(hourCue) else null
            if (half != null) {
                frequency = Frequency.MINUTES
                interval = if (half.groupValues[1] == "полчаса") 30 else 90
            } else if (hourly != null) {
                interval = hourly.groupValues[1].takeIf(String::isNotEmpty)?.let(VoiceParser::numeric) ?: 1
                frequency = unitOf(hourly.groupValues[2])
            }
            if (half != null || hourly != null) take(everyDay)
        }
        if (frequency == null) {
            take(cue)?.let {
                interval = it.groupValues[1].takeIf(String::isNotEmpty)?.let(VoiceParser::numeric) ?: 1
                frequency = unitOf(it.groupValues[2])
            } ?: take(adverbCue)?.let {
                frequency = when (it.groupValues[1]) {
                    "ежечасно" -> Frequency.HOURS
                    "ежедневно" -> Frequency.DAYS
                    "еженедельно" -> Frequency.WEEKS
                    "ежемесячно" -> Frequency.MONTHS
                    else -> Frequency.YEARS
                }
            } ?: take(genitiveCue)?.let { frequency = unitOf(it.groupValues[1]) }
        }
        // Parts that only mean a repeat next to a word saying how often.
        if (frequency == Frequency.MONTHS && monthRule == null && nth == null && day == null) {
            nth = take(nthWeekdayBare)?.let(::nthOf)
            if (nth == null) take(dayAfterMonthly)?.let {
                day = monthDay(it.groupValues[1]) ?: return null
            }
        }
        if (days.isEmpty() && frequency in setOf(Frequency.WEEKS, Frequency.MINUTES, Frequency.HOURS)) {
            days = take(plainDays)?.let(::daysOf).orEmpty()
        }
        var from: LocalTime? = null
        var until: LocalTime? = null
        if (frequency == Frequency.MINUTES || frequency == Frequency.HOURS) {
            val both = take(window)
            val end = if (both == null) take(untilOnly) else null
            val begin = if (both == null) take(fromOnly) else null
            val opening = when {
                both != null -> clockOf(both.groupValues[1], both.groupValues[2])
                begin != null -> clockOf(begin.groupValues[1], begin.groupValues[2])
                else -> null
            } ?: waking.from
            // The end as said: the hour and the part of the day.
            val said = both?.let { it.groupValues[3] to it.groupValues[4] }
                ?: end?.takeIf { it.groupValues[1].isNotEmpty() }?.let { it.groupValues[1] to it.groupValues[2] }
            // Midnight stands for the end of the day.
            var closing = when {
                said != null -> clockOf(said.first, said.second) ?: LocalTime.MIDNIGHT
                end != null -> LocalTime.MIDNIGHT // Until the end of the day
                else -> waking.until ?: LocalTime.MIDNIGHT
            }
            // Default to 09:00–18:00 for a 9 to 6 range. Explicit night and midnight cues take priority.
            if (said != null && said.second.isEmpty() && said.first !in setOf("полуночи", "полудня") &&
                ':' !in said.first && closing <= opening && closing.hour in 1..11 && closing.hour + 12 > opening.hour) {
                closing = closing.plusHours(12)
            }
            // A 23:00 start after waking hours runs until midnight.
            if (begin != null && end == null && DayWindow.scaled(closing) <= DayWindow.scaled(opening)) {
                closing = LocalTime.MIDNIGHT
            }
            val hours = DayWindow.of(opening, closing)
            from = hours.from
            until = hours.until
        }

        val monthly = frequency == Frequency.MONTHS
        val repeatInterval = interval.coerceIn(Recurrence.intervals(frequency ?: Frequency.DAYS))
        val result = when {
            monthRule != null -> SpokenRepeat(Recurrence(Frequency.MONTHS, if (monthly) repeatInterval else 1,
                monthRule = monthRule!!), ranges)
            nth != null -> SpokenRepeat(Recurrence(Frequency.MONTHS, if (monthly) repeatInterval else 1,
                setOf(nth!!.second), MonthRule.WEEKDAY, nth!!.first), ranges)
            day != null && (everyMonthDay || monthly) -> {
                val rule = Recurrence(Frequency.MONTHS, if (monthly) repeatInterval else 1)
                SpokenRepeat(rule, ranges, monthAnchor(day!!, rule, today))
            }
            frequency == Frequency.MINUTES || frequency == Frequency.HOURS -> SpokenRepeat(
                Recurrence(frequency!!, repeatInterval, days, from = from, until = until), ranges)
            days.isNotEmpty() -> {
                val every = if (frequency == Frequency.WEEKS) repeatInterval else 1
                // One weekday every week is the classic weekly rule: the anchor carries the day.
                if (days.size == 1 && every == 1) SpokenRepeat(Recurrence.WEEKLY, ranges, today.with(days.single()), period)
                else SpokenRepeat(Recurrence(Frequency.WEEKS, every, days), ranges, today, period)
            }
            frequency != null -> SpokenRepeat(Recurrence(frequency!!, repeatInterval), ranges, period = period)
            day != null -> SpokenRepeat(Recurrence.ONCE, ranges, dayOfMonth = day)
            else -> null
        } ?: return null
        if (!result.rule.once) take(leftoverVerb)
        return result.copy(ranges = ranges.toList())
    }

    private fun unitOf(word: String) = when {
        word.startsWith("мин") -> Frequency.MINUTES
        word.startsWith("час") -> Frequency.HOURS
        word.startsWith("недел") -> Frequency.WEEKS
        word.startsWith("месяц") -> Frequency.MONTHS
        word.startsWith("год") || word == "лет" -> Frequency.YEARS
        else -> Frequency.DAYS
    }

    private fun daysOf(match: MatchResult): Set<DayOfWeek> =
        stems.indices.filter { stems[it] in match.value }.map { DayOfWeek.of(it + 1) }.toSet()

    private fun nthOf(match: MatchResult): Pair<Int, DayOfWeek> {
        val word = match.groupValues[1]
        val week = word.first().digitToIntOrNull() ?: listOf("перв", "втор", "трет", "четверт").indexOfFirst(word::startsWith)
            .let { if (it < 0) -1 else it + 1 }
        return week to DayOfWeek.of(single.split('|').indexOf(match.groupValues[2]) + 1)
    }

    private fun monthDay(value: String): Int? {
        val neuterIndex = neuter.indexOf(value)
        val day = when {
            neuterIndex >= 0 -> neuterIndex + 1
            value == "тридцатое" -> 30
            value == "тридцать первое" -> 31
            value.startsWith("двадцать ") && value.substringAfterLast(' ') in neuter ->
                21 + neuter.indexOf(value.substringAfterLast(' '))
            else -> VoiceParser.dayOfMonth(value)
        }
        return day.takeIf { it in 1..31 }
    }

    /**
     * The anchor of a monthly repeat on [day]. Every month: January, which has every day.
     * Every N months: the first coming month that has the day, so the count starts there.
     */
    private fun monthAnchor(day: Int, rule: Recurrence, today: LocalDate): LocalDate {
        if (rule.interval == 1) return LocalDate.of(today.year, 1, day)
        return generateSequence(YearMonth.from(today)) { it.plusMonths(1) }
            .filter { day <= it.lengthOfMonth() }.map { it.atDay(day) }.first { it >= today }
    }

    private fun clockOf(token: String, suffix: String): LocalTime? {
        if (token == "полуночи") return LocalTime.MIDNIGHT
        if (token == "полудня") return LocalTime.NOON
        val (hour, minute) = when {
            ':' in token -> token.split(':').let { it[0].toInt() to it[1].toInt() }
            token == "часу" || token == "часа" -> 1 to 0
            else -> VoiceParser.numeric(token) to 0
        }
        val adjusted = VoiceParser.hourOf(hour, suffix)
        return if (adjusted in 0..23 && minute in 0..59) LocalTime.of(adjusted, minute) else null
    }
}
