package io.github.bazzz01010101.unforget

import java.time.DateTimeException
import java.time.Duration
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

internal object VoiceParser {
    private val numbers = mapOf(
        "ноль" to 0, "один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "две" to 2,
        "три" to 3, "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8,
        "девять" to 9, "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12,
        "тринадцать" to 13, "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16,
        "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19, "двадцать" to 20,
        "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50, "шестьдесят" to 60,
        "семьдесят" to 70, "восемьдесят" to 80, "девяносто" to 90, "сто" to 100
    )
    private val wordNumber = numbers.keys.sortedByDescending(String::length).joinToString("|")
    private val tens = numbers.filterValues { it in 20..90 }.keys.joinToString("|")
    private val ones = numbers.filterValues { it in 1..9 }.keys.joinToString("|")
    private val number = """(?:\d{1,5}|(?:$tens)\s+(?:$ones)|$wordNumber)"""
    private val unit = """минут(?:а|у|ы)?|час(?:а|ов)?|день|дня|дней|сутки|суток|недел(?:ю|и|ь)|месяц(?:а|ев)?|год(?:а)?|лет"""
    private val portion = """(?:(?:$number)\s+)?(?:$unit)(?![\p{L}\d])"""
    private val units = Regex("""(?:($number)\s+)?($unit)(?![\p{L}\d])""")
    private val advance = Regex("""(?<![\p{L}])(?:заранее\s+|(?:напомни(?:ть)?|предупреди(?:ть)?)\s+)за\s+($portion(?:\s+(?:и\s+)?$portion)*)""")
    private const val dayPart = "утром|ночью"
    private const val timeSuffix = "утра|утром|ночи|ночью|дня|вечера"
    private val relative = Regex("""(?<![\p{L}])через\s+(полчаса|полтора\s+часа|$portion(?:\s+(?:и\s+)?$portion)*)(?:\s+($dayPart))?(?![\p{L}])""")
    private val dateWords = Regex("""(?<![\p{L}])(послезавтра|завтра|сегодня)(?:\s+($dayPart))?(?![\p{L}])""")
    private val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля",
        "августа", "сентября", "октября", "ноября", "декабря")
    private val monthNames = months.joinToString("|")
    private val ordinal = listOf("первого", "второго", "третьего", "четвертого", "пятого",
        "шестого", "седьмого", "восьмого", "девятого", "десятого", "одиннадцатого",
        "двенадцатого", "тринадцатого", "четырнадцатого", "пятнадцатого", "шестнадцатого",
        "семнадцатого", "восемнадцатого", "девятнадцатого", "двадцатого")
    private val ordinalNames = ordinal.joinToString("|")
    private val ordinalUnits = ordinal.take(9).joinToString("|")
    internal val spokenDay = """(?:двадцать\s+(?:$ordinalUnits)|тридцать\s+первого|тридцатого|$ordinalNames)"""
    private val calendarDate = Regex("""(?<![\p{L}\d])(\d{1,2}|$spokenDay)\s+($monthNames)(?:\s+(\d{4})(?:\s+год(?:а)?|\s*г\.)?)?(?![\p{L}\d])""")
    private val dottedDate = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?(?![\d.])""")
    private val weekdays = listOf("понедельник", "вторник", "среду", "четверг", "пятницу", "субботу", "воскресенье")
    private val weekdayNames = weekdays.joinToString("|")
    private val weekday = Regex("""(?<![\p{L}])в\s+($weekdayNames)(?![\p{L}])""")
    private val clock = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?(?:в|на)\s+($number)(?::(\d{2})|\s+(?:час(?:а|ов)?)(?![\p{L}]))?(?:\s+($timeSuffix))?(?![\p{L}\d:])""")
    private val explicitClock = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?(\d{1,2}):(\d{2})(?:\s+($timeSuffix))?(?![\p{L}\d:])""")
    private val separateDayPart = Regex("""(?:^\s*(?:напомни(?:ть)?(?:\s+мне)?\s+)?($dayPart)\b|\b($dayPart)\s*[.!?]?$)""")
    private val leadingCommand = Regex("""^\s*напомни(?:ть)?(?:\s+мне)?(?=[\s,:]|$)""", RegexOption.IGNORE_CASE)

    fun parse(input: String, now: ZonedDateTime, defaultTime: LocalTime?): Draft {
        var title = input.trim()
        fun remove(match: MatchResult) {
            title = title.replaceRange(match.range, " ")
        }
        fun match(pattern: Regex) = pattern.find(title.map { it.lowercaseChar() }.joinToString("").replace('ё', 'е'))

        val today = now.toLocalDate()
        val repeat = RepeatSpeech.find(title, today)
        if (repeat != null) title = title.replaceRange(repeat.range, " ")
        val advanceMatch = match(advance)
        val warning = advanceMatch?.let { interval(it.groupValues[1]) }
        if (advanceMatch != null) remove(advanceMatch)

        var period = ""
        fun result(date: LocalDate?, time: LocalTime?): Draft {
            val anchor = repeat?.anchor ?: date ?: today
            var first = repeat?.rule?.onOrAfter(date ?: today, anchor) ?: date
            if (repeat != null && first == today && time != null && !today.atTime(time).atZone(now.zone).isAfter(now)) {
                first = repeat.rule.onOrAfter(today.plusDays(1), anchor)
            }
            val event = (first ?: today).atTime(time ?: now.toLocalTime()).atZone(now.zone)
            val advanceMinutes = warning?.let { Duration.between(it.shift(event, -1), event).toMinutes() } ?: 0L
            val checkMorning = time != null && time > LocalTime.MIDNIGHT && time <= LocalTime.of(8, 0) &&
                period !in setOf("утра", "утром", "ночи", "ночью")
            return Draft(clean(title), first, time, advanceMinutes, checkMorning,
                repeat?.rule ?: Recurrence.ONCE, if (repeat != null) anchor else null)
        }

        val relativeTime = match(relative)?.let { phrase ->
            val offset = interval(phrase.groupValues[1])
            val target = offset.shift(now, 1)
            if (!target.isAfter(now)) return@let null
            period = phrase.groupValues[2]
            remove(phrase)
            if (offset.months == 0L && offset.weeks == 0L) {
                return result(target.toLocalDate(), target.toLocalTime().withNano(0))
            }
            target
        }

        var date: LocalDate? = relativeTime?.toLocalDate()
        var saidToday = false
        val dateMatch = if (date == null) match(calendarDate) ?: match(dottedDate) else null
        if (dateMatch != null) {
            val day = dayOfMonth(dateMatch.groupValues[1])
            val monthValue = dateMatch.groupValues[2]
            val month = monthValue.toIntOrNull() ?: (months.indexOf(monthValue) + 1)
            val year = dateMatch.groupValues[3].toIntOrNull()
            date = calendar(day, month, year, today)
            if (date != null) remove(dateMatch)
        }
        if (date == null && dateMatch == null) {
            match(dateWords)?.let {
                val days = when (it.groupValues[1]) {
                    "послезавтра" -> 2L
                    "завтра" -> 1L
                    else -> 0L
                }
                period = it.groupValues[2]
                saidToday = it.groupValues[1] == "сегодня"
                date = today.plusDays(days)
                remove(it)
            }
            if (date == null) match(weekday)?.let {
                val day = DayOfWeek.of(weekdays.indexOf(it.groupValues[1]) + 1)
                date = today.with(TemporalAdjusters.nextOrSame(day))
                remove(it)
            }
        }

        val clockMatch = match(clock) ?: match(explicitClock)
        var time: LocalTime? = null
        if (clockMatch != null) {
            val originalHour = numeric(clockMatch.groupValues[2])
            val minute = clockMatch.groupValues[3].toIntOrNull() ?: 0
            period = clockMatch.groupValues[4].ifEmpty { clockMatch.groupValues[1].ifEmpty { period } }
            if (originalHour in 0..23 && minute in 0..59) {
                remove(clockMatch)
                if (period.isEmpty()) match(separateDayPart)?.let {
                    period = it.groupValues[1].ifEmpty { it.groupValues[2] }
                    remove(it)
                }
                val hour = when (period) {
                    "утра", "утром", "ночи", "ночью" -> if (originalHour == 12) 0 else originalHour
                    "вечера", "дня" -> if (originalHour in 1..11) originalHour + 12 else originalHour
                    else -> originalHour
                }
                time = LocalTime.of(hour, minute)
                if (repeat == null && dateMatch == null && (date == null || saidToday)) {
                    val next = nextTime(hour, minute, period.isNotEmpty(), now)
                    if (date == null || next.toLocalDate() == today) {
                        date = next.toLocalDate()
                        time = next.toLocalTime()
                    }
                }
            }
        } else if (date != null || repeat != null) {
            time = relativeTime?.toLocalTime()?.withNano(0) ?: defaultTime
        }
        return result(date, time)
    }

    private fun clean(title: String) = title.replace(leadingCommand, "")
        .trim(' ', ',', '.', ':', '—', '-')
        .replace(Regex("""\s{2,}"""), " ")

    private fun numeric(value: String): Int = value.toIntOrNull()
        ?: value.split(Regex("""\s+""")).sumOf { numbers[it] ?: 0 }

    internal fun dayOfMonth(value: String): Int = value.toIntOrNull() ?: when {
        value == "тридцать первого" -> 31
        value == "тридцатого" -> 30
        value.startsWith("двадцать ") -> 21 + ordinal.indexOf(value.substringAfterLast(' '))
        else -> ordinal.indexOf(value) + 1
    }

    private data class Interval(val months: Long = 0, val weeks: Long = 0, val minutes: Long = 0) {
        fun shift(base: ZonedDateTime, direction: Int): ZonedDateTime = base
            .plusMonths(direction * months).plusWeeks(direction * weeks).plusMinutes(direction * minutes)
    }

    private fun interval(value: String): Interval = when (value.trim()) {
        "полчаса" -> Interval(minutes = 30)
        "полтора часа" -> Interval(minutes = 90)
        else -> {
            var months = 0L
            var weeks = 0L
            var minutes = 0L
            for (part in units.findAll(value)) {
                val count = part.groupValues[1].takeIf(String::isNotEmpty)?.let(::numeric)?.toLong() ?: 1L
                val unit = part.groupValues[2]
                when {
                    unit.startsWith("год") || unit == "лет" -> months += count * 12
                    unit.startsWith("месяц") -> months += count
                    unit.startsWith("недел") -> weeks += count
                    unit.startsWith("мин") -> minutes += count
                    unit.startsWith("час") -> minutes += count * 60
                    else -> minutes += count * 1440
                }
            }
            Interval(months, weeks, minutes)
        }
    }

    private fun calendar(day: Int, month: Int, year: Int?, today: LocalDate): LocalDate? {
        val years = year?.let(::listOf) ?: (today.year..today.year + 4).toList()
        return years.firstNotNullOfOrNull { candidate ->
            try {
                LocalDate.of(candidate, month, day).takeIf { year != null || !it.isBefore(today) }
            } catch (_: DateTimeException) {
                null
            }
        }
    }
}
