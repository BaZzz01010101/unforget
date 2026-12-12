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
 * [Frequency.MINUTES] and [Frequency.HOURS] repeat inside a daily window from [from] (the anchor's time when
 * null) to [until] (the end of the day when null), on [weekdays] (empty: every day).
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
     * hourly rules take the first slot of the window from the start of [start]'s day that is not before [now].
     */
    fun firstAt(start: LocalDateTime, now: ZonedDateTime): ZonedDateTime {
        if (!intraday) {
            val day = onOrAfter(start.toLocalDate(), start.toLocalDate())
            return day.atTime(start.toLocalTime()).atZone(now.zone)
        }
        val opening = start.toLocalDate().atTime(from ?: start.toLocalTime()).atZone(now.zone).minusMinutes(1)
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
        val start = from ?: anchor.toLocalTime()
        val end = until ?: LocalTime.MAX
        var day = after.toLocalDate()
        repeat(8) {
            if (runsOn(day)) {
                var time = start
                while (true) {
                    val candidate = day.atTime(time).atZone(after.zone)
                    if (candidate.isAfter(after)) return candidate
                    val later = time.plusMinutes(stepMinutes)
                    // Stop at the end of the window or when the step runs past midnight.
                    if (later <= time || later > end) break
                    time = later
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

    private val window: String? get() {
        val start = from ?: return until?.let { "до ${it.format(CLOCK)}" }
        return if (until == null) "с ${start.format(CLOCK)}" else "${start.format(CLOCK)}–${until.format(CLOCK)}"
    }

    /** Problems that keep this rule from being saved, as a short sentence; null when the rule is fine. */
    fun problem(): String? = when {
        interval !in intervals(frequency) -> "Интервал: от ${intervals(frequency).first} до ${intervals(frequency).last}"
        frequency == Frequency.MONTHS && monthRule == MonthRule.WEEKDAY && (weekdays.size != 1 || week !in setOf(-1, 1, 2, 3, 4)) ->
            "Выбери день недели месяца"
        intraday && from != null && until != null && until <= from -> "Конец окна должен быть позже начала"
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
    private val clockToken = """(\d{1,2}:\d{2}|${VoiceParser.countPattern})(?:\s+час(?:а|ов)?)?(?:\s+(утра|дня|вечера|ночи))?"""
    private val window = words("""(?:с|от)\s+$clockToken\s+(?:до|по)\s+$clockToken""")
    private val untilOnly = words("""до\s+(?:конца\s+дня|$clockToken)""")
    private val fromOnly = words("""(?:начиная\s+)?с\s+$clockToken""")

    fun find(text: String, today: LocalDate): SpokenRepeat? {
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
            take(halfCue)?.let {
                frequency = Frequency.MINUTES
                interval = if (it.groupValues[1] == "полчаса") 30 else 90
            } ?: take(hourCue)?.let {
                interval = it.groupValues[1].takeIf(String::isNotEmpty)?.let(VoiceParser::numeric) ?: 1
                frequency = unitOf(it.groupValues[2])
            }
            if (frequency != null) take(everyDay)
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
            if (nth == null) take(dayAfterMonthly)?.let { day = it.groupValues[1].toInt() }
        }
        if (days.isEmpty() && frequency in setOf(Frequency.WEEKS, Frequency.MINUTES, Frequency.HOURS)) {
            days = take(plainDays)?.let(::daysOf).orEmpty()
        }
        var from: LocalTime? = null
        var until: LocalTime? = null
        if (frequency == Frequency.MINUTES || frequency == Frequency.HOURS) {
            take(window)?.let {
                from = clockOf(it.groupValues[1], it.groupValues[2])
                until = clockOf(it.groupValues[3], it.groupValues[4])
            } ?: run {
                take(untilOnly)?.let { until = if (it.groupValues[1].isEmpty()) null else clockOf(it.groupValues[1], it.groupValues[2]) }
                take(fromOnly)?.let { from = clockOf(it.groupValues[1], it.groupValues[2]) }
            }
            val start = from
            val end = until
            // Interpret a 9 to 6 range as 09:00 to 18:00.
            if (start != null && end != null && end <= start && end.hour < 12 && end.hour + 12 > start.hour) {
                until = end.plusHours(12)
            }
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
        val (hour, minute) = if (':' in token) token.split(':').let { it[0].toInt() to it[1].toInt() }
            else VoiceParser.numeric(token) to 0
        val adjusted = VoiceParser.hourOf(hour, suffix)
        return if (adjusted in 0..23 && minute in 0..59) LocalTime.of(adjusted, minute) else null
    }
}
