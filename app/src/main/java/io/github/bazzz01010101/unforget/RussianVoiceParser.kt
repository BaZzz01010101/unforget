package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal object RussianVoiceParser : VoiceParser {
    private val numbers = mapOf(
        "ноль" to 0, "один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "две" to 2, "пару" to 2,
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
    /** A count expressed in digits or words up to one hundred. */
    internal val countPattern = number
    private val unit = """минут(?:а|у|ы)?|час(?:а|ов)?|день|дня|дней|сутки|суток|недел(?:ю|и|ь)|месяц(?:а|ев)?|год(?:а)?|лет"""
    private val portion = """(?:(?:$number)\s+)?(?:$unit)(?![\p{L}\d])"""
    private val units = Regex("""(?:($number)\s+)?($unit)(?![\p{L}\d])""")
    /** A duration used for relative times and advance alerts. */
    private val fractionalHours = Regex("""($number)\s+с\s+половиной\s+час(?:а|ов)?""")
    private val amount = """(?:полчаса|полгода|(?:полтора|1[.,]5)\s+часа|четверть\s+часа|час(?:\s+с|,)\s+половиной|(?:$number)\s+с\s+половиной\s+час(?:а|ов)?|$portion(?:\s+(?:и\s+)?$portion)*)"""
    private val startTimer = Regex("""^засей?ки,? (?:пожалуйста,? )?""")
    private val timerCommand = Regex("""(?:пожалуйста[ ,]+)?(?:(?:поставь|поставить|запусти|запустить|включи|заведи|установи|установить|начни|задай)(?: мне)? )?(?:таймер|обратн(?:ый|ая) отс?чет) (?:на )?($amount)(?: пожалуйста)?""")
    override fun timerMinutes(input: String): Int? {
        val phrase = input.lowercase().replace('ё','е').trim().trimEnd('.', '!', '?')
            .replace(Regex("""\s+"""), " ").replace(Regex("""\bмин\.?$"""), "минут")
            .replace(Regex("""\b(час(?:а|ов)?),\s+(?=$number минут)"""), "$1 ")
        val span = timerCommand.matchEntire(phrase.replaceFirst(startTimer, "таймер на "))?.let { interval(it.groupValues[1]) } ?: return null
        return span.minutes.takeIf { it in 1..720 && span.days == 0L && span.weeks == 0L && span.months == 0L }?.toInt()
    }

    private const val dayPart = "утром|днем|вечером|ночью"
    private const val timeSuffix = "утра|утром|ночи|ночью|дня|днем|вечера|вечером"
    private const val advanceVerb = """(?:(?:напомни|предупреди)(?:ть|те)?|(?<!\bкто\s)(?<!\bон\s)(?<!\bона\s)(?:напомнит|предупредит))(?:\s+(?:мне|меня|нас|об\s+этом))?,?"""
    private const val advanceTail = """заранее|до\s+(?:начала|встречи|события|этого)"""
    private val advance = Regex("""(?<![\p{L}])(?:(?:заранее|$advanceVerb)\s+за\s+($amount)(?:\s+(?:$advanceTail))?|за\s+($amount)\s+(?:$advanceTail)(?:\s+$advanceVerb)?)(?![\p{L}])""")
    private val relative = Regex("""(?<![\p{L}])через\s+($amount)(?:\s+($dayPart))?(?![\p{L}])""")
    private val dateWords = Regex("""(?<![\p{L}])(после\s*завтра|завтра|сегодня)(?:\s+($dayPart))?(?![\p{L}])""")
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
    private val weekday = Regex("""(?<![\p{L}])во?\s+(?:эт(?:у|от|о)\s+)?($weekdayNames)(?![\p{L}])""")
    private val leadingWeekday = Regex("""^(среду|пятницу|субботу),?(?=\s+в\s)""")
    private val midnightMinutes = Regex("""\b((?:сегодня|завтра|послезавтра) в )0,?([0-5]\d)(?=[.!?]?$)""", RegexOption.IGNORE_CASE)
    /** Context that marks a quantity or multiplier, such as four people or twice. */
    private const val counted = """(?:человек(?:а)?|раз(?:а)?|штук(?:и|а)?|рубл(?:ь|я|ей)|процент(?:а|ов)?|этаж(?:а|е)?|ряд(?:а|у)?|класс(?:а|е)?|литр(?:а|ов)?|порци(?:я|и|й)|минут(?:а|у|ы)?|секунд(?:а|у|ы)?|день|дня|дней|сутки|суток|недел(?:ю|и|ь)|месяц(?:а|ев)?|год(?:а)?|лет)(?![\p{L}])"""
    private val clock = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?(в|на)\s+($number)(?::(\d{2})|\s+(?:час(?:а|ов)?)(?![\p{L}]))?(?:\s+($timeSuffix))?(?![\p{L}\d:])(?!\s+$counted(?!\s+рождения\b))""")
    private val explicitClock = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?(\d{1,2}):(\d{2})(?:\s+($timeSuffix))?(?![\p{L}\d:])""")
    private val hourOrdinals = ordinal.take(12)
    private val hourWord = Regex("""(?<![\p{L}\d])в\s+час\s+($timeSuffix)(?![\p{L}])""")
    private val spokenMinutes = numbers.filterValues { it in 10..59 }.keys.joinToString("|")
    private val compactClock = Regex("""(?<![\p{L}\d])в\s+(час|$number)\s+(ноль\s+(?:ноль|$ones)|(?:$tens)\s+(?:$ones)|$spokenMinutes)(?:\s+($timeSuffix))?(?![\p{L}\d])(?!\s+$counted)""")
    private val clockWithUnits = Regex("""(?<![\p{L}\d])в\s+($number)\s+час(?:а|ов)?\s+($number)\s+минут(?:у|ы)?(?:\s+($timeSuffix))?(?![\p{L}\d])""")
    private val ordinalHours = hourOrdinals.joinToString("|")
    private val pastHour = Regex("""(?<![\p{L}\d])в\s+(?:(четверть)\s+|($number)\s+минут(?:у|ы)?\s+|пол\s*)($ordinalHours)(?:\s+($timeSuffix))?(?![\p{L}\d])""")
    private val halfPast = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?в\s+половине\s+($ordinalHours|\d{1,2}(?:-?го)?)(?:\s+($timeSuffix))?(?![\p{L}\d])""")
    private val beforeHour = Regex("""(?<![\p{L}\d])(?:($dayPart)\s+)?(?:в\s+)?без\s+(четверти|пяти|десяти|пятнадцати|двадцати пяти|двадцати|$number)\s+(?:минут\s+)?(час|$number)(?:\s+($timeSuffix))?(?![\p{L}\d:])""")
    private val noonWords = Regex("""(?<![\p{L}\d])в\s+(полдень|полночь)(?![\p{L}])""")
    private val separateDayPart = Regex("""(?:^\s*(?:напомни(?:ть)?(?:\s+мне)?\s+)?($dayPart)(?![\p{L}])|(?<![\p{L}])($dayPart)\s*[.!?]?$)""")
    private val startingTomorrow = Regex("""\bначиная\s+с\s+завтрашнего\s+дня\b""", RegexOption.IGNORE_CASE)
    private val reminderTask = Regex("""^\s*напомнить\s+(?!мне\b)\p{L}+\s+(?:о|об|про)\s""", RegexOption.IGNORE_CASE)
    private val leadingCommand = Regex("""^\s*(?:(?:поставь|создай)\s+напоминание|напомни(?:ть)?|напоминание)(?:\s+мне)?(?:\s*,?\s*пожалуйста)?(?:\s*,?\s*что(?:бы)?)?(?=[\s,:]|$)""", RegexOption.IGNORE_CASE)
    private val spaceBeforePunctuation = Regex("""\s+([,.!?;:])""")
    private val repeatedCommas = Regex("""([,;:])(?:\s*[,;:])+""")

    /** [fixed] marks an unambiguous time of day such as noon. */
    private data class ClockHit(val range: IntRange, val hour: Int, val minute: Int, val period: String, val fixed: Boolean = false)

    /** [waking] are the hours a repeat within a day runs in when the phrase names none. */
    private val alertVerb = Regex("""(?<![\p{L}])$advanceVerb\s+""", RegexOption.IGNORE_CASE)
    private val alertSeparator = Regex("""\s*,(?!5\s+часа\b)\s*(?:и\s+)?|\s+и\s+(?=за\s|накануне|с вечера|утром|в день|в момент)""", RegexOption.IGNORE_CASE)
    private val leadPart = Regex("""за\s+($amount)""")
    private val dayClock = Regex("""(накануне|с вечера|за (?:один |1 )?день|утром|в день события)\s+(в .+)""")

    private fun alertPart(text: String): AlertRule? {
        if (text == "в момент события") return AlertRule()
        leadPart.matchEntire(text)?.let { return interval(it.groupValues[1]).alertRule() }
        val (day, token) = dayClock.matchEntire(text)?.destructured ?: return null
        val hit = findClock(token) ?: return null
        if (hit.range != token.indices) return null
        val period = hit.period.ifEmpty { if (day == "с вечера") "вечером" else "" }
        val days = if (day == "утром" || day == "в день события") 0 else 1
        return AlertRule(clock = LocalTime.of(hourOf(hit.hour, period), hit.minute), days = days)
    }

    override fun parse(input: String, now: ZonedDateTime, defaultTime: LocalTime?, waking: DayWindow): Draft {
        // Preserve the decimal comma in ordinary quantities outside this final time slot.
        var title = input.trim().replace(midnightMinutes) { it.groupValues[1] + "0:" + it.groupValues[2] }
        val spoken = RussianRepeatSpeech.find(title, now.toLocalDate(), waking)
        // Mask the repeat first. Its window can overlap a cue, and either may follow the alerts.
        if (spoken != null) {
            val masked = title.toCharArray()
            for (range in spoken.ranges) masked.fill(' ', range.first, range.last + 1)
            title = masked.concatToString().replace(startingTomorrow, "завтра")
        }
        val list = parseAlertList(title, alertVerb, alertSeparator, ::alertPart)
        if (list != null) title = list.first

        fun remove(range: IntRange) {
            title = title.replaceRange(range, " ")
        }
        fun lower() = title.map { it.lowercaseChar() }.joinToString("").replace('ё', 'е')
        fun match(pattern: Regex) = pattern.find(lower())

        val today = now.toLocalDate()
        var period = ""
        fun hear(part: String) {
            if (part.isNotEmpty()) period = part
        }
        fun passed(date: LocalDate, time: LocalTime) = !date.atTime(time).atZone(now.zone).isAfter(now)

        spoken?.let { hear(it.period) }
        val repeat = spoken?.takeUnless { it.rule.once }
        val namedMonthDay = spoken?.dayOfMonth.takeIf { repeat == null }
        val advanceMatch = match(advance)
        val warning = advanceMatch?.let { interval(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
        if (advanceMatch != null) remove(advanceMatch.range)

        fun result(date: LocalDate?, time: LocalTime?): Draft {
            val draft = resolveDraft(clean(title), date, time, now, repeat, warning,
                period in setOf("утра", "утром", "ночи", "ночью"))
            return if (list == null) draft else draft.withAlerts(list.second, now.zone)
        }

        val relativeTime = match(relative)?.let { phrase ->
            val offset = interval(phrase.groupValues[1])
            val target = offset.shift(now, 1)
            if (!target.isAfter(now)) return@let null
            remove(phrase.range)
            // Minutes and hours set the exact moment; whole days, weeks and months only pick the day.
            if (offset.minutes != 0L) return result(target.toLocalDate(), target.toLocalTime().withNano(0))
            hear(phrase.groupValues[2])
            target
        }

        var date: LocalDate? = relativeTime?.toLocalDate()
        var saidToday = false
        var namedWeekday = false
        val dateMatch = if (date == null) match(calendarDate) ?: match(dottedDate) else null
        if (dateMatch != null) {
            val day = dayOfMonth(dateMatch.groupValues[1])
            val monthValue = dateMatch.groupValues[2]
            val month = monthValue.toIntOrNull() ?: (months.indexOf(monthValue) + 1)
            val year = dateMatch.groupValues[3].toIntOrNull()
            val found = calendar(day, month, year, today)
            if (found != null) {
                date = found
                remove(dateMatch.range)
                // In Friday, December 18, the weekday repeats the calendar date.
                match(weekday)?.takeIf { dayOfWeek(it) == found.dayOfWeek }?.let { remove(it.range) }
            }
        }
        // A request to call on the 15th means the next 15th.
        val monthDay = namedMonthDay?.takeIf { date == null && dateMatch == null }
        if (monthDay != null) date = nextMonthDay(monthDay, today)
        if (date == null && dateMatch == null) {
            match(dateWords)?.let {
                val days = when (it.groupValues[1]) {
                    "сегодня" -> 0L
                    "завтра" -> 1L
                    else -> 2L
                }
                hear(it.groupValues[2])
                saidToday = it.groupValues[1] == "сегодня"
                date = today.plusDays(days)
                remove(it.range)
            }
            if (date == null) (match(weekday) ?: match(leadingWeekday))?.let {
                date = today.with(TemporalAdjusters.nextOrSame(dayOfWeek(it)))
                namedWeekday = true
                remove(it.range)
            }
        }

        val clockHit = findClock(lower())
        var time: LocalTime? = null
        if (clockHit != null) {
            remove(clockHit.range)
            hear(clockHit.period)
            if (period.isEmpty()) match(separateDayPart)?.let {
                hear(it.groupValues[1].ifEmpty { it.groupValues[2] })
                remove(it.range)
            }
            val hour = hourOf(clockHit.hour, period)
            time = LocalTime.of(hour, clockHit.minute)
            if (repeat == null && dateMatch == null && monthDay == null && (date == null || saidToday)) {
                val next = nextTime(hour, clockHit.minute, period.isNotEmpty() || clockHit.fixed, now)
                if (date == null || next.toLocalDate() == today) {
                    date = next.toLocalDate()
                    time = next.toLocalTime()
                }
            }
        } else if ((date != null || repeat != null) && repeat?.rule?.intraday != true) {
            time = dayPartTime(period, defaultTime)
                ?: relativeTime?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES)
                ?: defaultTime
            // Let the user pick a time when a date-only request for today would be in the past.
            if (saidToday && time != null && passed(today, time)) time = null
        }
        val day = date
        if (namedWeekday && day == today && time != null && passed(today, time)) date = today.plusWeeks(1)
        if (monthDay != null && day == today && time != null && passed(today, time)) date = nextMonthDay(monthDay, today.plusDays(1))
        return result(date, time)
    }

    private fun findClock(text: String): ClockHit? {
        hourWord.find(text)?.let { return ClockHit(it.range, 1, 0, it.groupValues[1]) }
        (clockWithUnits.find(text) ?: compactClock.find(text))?.let {
            val hour = if (it.groupValues[1] == "час") 1 else numeric(it.groupValues[1])
            val minute = numeric(it.groupValues[2])
            if (hour in 0..23 && minute in 0..59) return ClockHit(it.range, hour, minute, it.groupValues[3])
        }
        pastHour.find(text)?.let {
            val minute = when {
                it.groupValues[1].isNotEmpty() -> 15
                it.groupValues[2].isNotEmpty() -> numeric(it.groupValues[2])
                else -> 30
            }
            val hour = hourOrdinals.indexOf(it.groupValues[3])
            if (minute in 1..59) return ClockHit(it.range, if (hour == 0) 12 else hour, minute, it.groupValues[4])
        }
        beforeHour.find(text)?.let { m ->
            val minutes = when (val value = m.groupValues[2]) {
                "пяти" -> 5
                "десяти" -> 10
                "четверти", "пятнадцати" -> 15
                "двадцати" -> 20
                "двадцати пяти" -> 25
                else -> numeric(value)
            }
            val next = if (m.groupValues[3] == "час") 1 else numeric(m.groupValues[3])
            if (next in 1..24 && minutes in 1..59) return ClockHit(m.range,
                if (next == 1) 12 else next - 1, 60 - minutes, m.groupValues[4].ifEmpty { m.groupValues[1] })
        }
        halfPast.find(text)?.let { m ->
            val spoken = m.groupValues[2]
            val next = spoken.takeWhile(Char::isDigit).toIntOrNull() ?: (hourOrdinals.indexOf(spoken) + 1)
            // Russian half-hour expressions name the following hour. Halfway to eight means 7:30.
            if (next in 1..12) return ClockHit(m.range, if (next == 1) 12 else next - 1, 30,
                m.groupValues[3].ifEmpty { m.groupValues[1] })
        }
        noonWords.find(text)?.let {
            return ClockHit(it.range, if (it.groupValues[1] == "полдень") 12 else 0, 0, "", fixed = true)
        }
        clock.findAll(text).firstNotNullOfOrNull { m ->
            val hour = numeric(m.groupValues[3])
            val minute = m.groupValues[4].toIntOrNull() ?: 0
            val period = m.groupValues[5].ifEmpty { m.groupValues[1] }
            // A duration such as two hours needs minutes or a day period to be read as a clock time here.
            val isTime = m.groupValues[2] == "в" || m.groupValues[4].isNotEmpty() || period.isNotEmpty()
            ClockHit(m.range, hour, minute, period).takeIf { isTime && hour in 0..23 && minute in 0..59 }
        }?.let { return it }
        return explicitClock.findAll(text).firstNotNullOfOrNull { m ->
            val hour = m.groupValues[2].toInt()
            val minute = m.groupValues[3].toInt()
            ClockHit(m.range, hour, minute, m.groupValues[4].ifEmpty { m.groupValues[1] })
                .takeIf { hour in 0..23 && minute in 0..59 }
        }
    }

    internal fun hourOf(hour: Int, period: String): Int = when (period) {
        "утра", "утром" -> if (hour == 12) 0 else hour
        "ночи", "ночью" -> when (hour) {
            12 -> 0
            in 9..11 -> hour + 12
            else -> hour
        }
        "вечера", "вечером" -> if (hour in 1..11) hour + 12 else hour
        "дня", "днем" -> if (hour in 1..7) hour + 12 else hour
        else -> hour
    }

    /** The time a part of the day stands for when no hour was said. */
    private fun dayPartTime(period: String, defaultTime: LocalTime?): LocalTime? = when (period) {
        "утром" -> defaultTime?.takeIf { it.hour in 5..11 } ?: LocalTime.of(9, 0)
        "днем" -> LocalTime.of(13, 0)
        "вечером" -> LocalTime.of(19, 0)
        "ночью" -> LocalTime.of(23, 0)
        else -> null
    }

    private fun dayOfWeek(match: MatchResult) = DayOfWeek.of(weekdays.indexOf(match.groupValues[1]) + 1)

    private fun clean(title: String) = title.replace(spaceBeforePunctuation, "\$1")
        .replace(repeatedCommas, "\$1")
        .let { if (reminderTask.containsMatchIn(it)) it else it.replace(leadingCommand, "") }
        .trim(' ', ',', '.', ':', '—', '-')
        .replace(Regex("""\s{2,}"""), " ")

    internal fun numeric(value: String): Int = value.toIntOrNull()
        ?: value.split(Regex("""\s+""")).sumOf { numbers[it] ?: 0 }

    internal fun dayOfMonth(value: String): Int = value.toIntOrNull() ?: when {
        value == "тридцать первого" -> 31
        value == "тридцатого" -> 30
        value.startsWith("двадцать ") -> 21 + ordinal.indexOf(value.substringAfterLast(' '))
        else -> ordinal.indexOf(value) + 1
    }

    /** The first day on or after [from] that is the [day]th of its month; months without that day are skipped. */
    private fun nextMonthDay(day: Int, from: LocalDate): LocalDate =
        generateSequence(java.time.YearMonth.from(from)) { it.plusMonths(1) }
            .filter { day <= it.lengthOfMonth() }.map { it.atDay(day) }.first { !it.isBefore(from) }

    private fun interval(value: String): SpokenInterval = when (val normalized = value.trim().replace(Regex("""\s+"""), " ")) {
        "четверть часа" -> SpokenInterval(minutes = 15)
        "час, половиной" -> SpokenInterval(minutes = 90)
        "полчаса" -> SpokenInterval(minutes = 30)
        "полтора часа", "час с половиной", "1.5 часа", "1,5 часа" -> SpokenInterval(minutes = 90)
        "полгода" -> SpokenInterval(months = 6)
        else -> {
            val halfHours = fractionalHours.matchEntire(normalized)
            if (halfHours != null) SpokenInterval(minutes = numeric(halfHours.groupValues[1]) * 60L + 30)
            else parseUnits(normalized)
        }
    }

    private fun parseUnits(value: String): SpokenInterval {
        var months = 0L
        var weeks = 0L
        var days = 0L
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
                else -> days += count
            }
        }
        return SpokenInterval(months, weeks, days, minutes)
    }
}
