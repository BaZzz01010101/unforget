package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Recognizes repeat details in any order, including frequency (every two hours or once a week),
 * days (Mondays and Fridays or weekdays), monthly dates (the 15th,
 * the first Monday or last day of the month) and the hourly window (9 am to 6 pm).
 * Each part is found anywhere in the phrase and cut out before the next one is looked for.
 */
internal object RussianRepeatSpeech {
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
    private val dayNumber = """(\d{1,2}|${RussianVoiceParser.spokenDay}|$spokenNeuter)"""
    private val everyDayOfMonth = words("""кажд(?:ое|ого)\s+$dayNumber(?:-?(?:го|е))?\s+(?:число|числа)(?:\s+(?:каждого\s+)?месяца)?""")
    // Keep deadlines such as before or after the 15th in the title.
    private val dayOfMonth = words("""(?<!(?:до|к|по|после|с|от)\s)$dayNumber(?:-?(?:го|е))?\s+(?:числа|число)(?:\s+месяца)?""")
    private val dayAfterMonthly = words("""(\d{1,2})-?го""")

    // How often.
    private val count = RussianVoiceParser.countPattern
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
    private val genitiveHours = listOf("нуля", "одного", "двух", "трех", "четырех", "пяти", "шести",
        "семи", "восьми", "девяти", "десяти", "одиннадцати", "двенадцати", "тринадцати",
        "четырнадцати", "пятнадцати", "шестнадцати", "семнадцати", "восемнадцати",
        "девятнадцати", "двадцати", "двадцати одного", "двадцати двух", "двадцати трех")
    private val inflected = genitiveHours.sortedByDescending(String::length).joinToString("|")
    private val clockToken = """(\d{1,2}:\d{2}|${RussianVoiceParser.countPattern}|$inflected|полуночи|полудня|часу|часа(?=\s+(?:ночи|дня)))(?:\s+час(?:а|ов)?)?(?:\s+(утра|дня|вечера|ночи))?"""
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
                interval = hourly.groupValues[1].takeIf(String::isNotEmpty)?.let(RussianVoiceParser::numeric) ?: 1
                frequency = unitOf(hourly.groupValues[2])
            }
            if (half != null || hourly != null) take(everyDay)
        }
        if (frequency == null) {
            take(cue)?.let {
                interval = it.groupValues[1].takeIf(String::isNotEmpty)?.let(RussianVoiceParser::numeric) ?: 1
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
            else -> RussianVoiceParser.dayOfMonth(value)
        }
        return day.takeIf { it in 1..31 }
    }

    private fun clockOf(token: String, suffix: String): LocalTime? {
        if (token == "полуночи") return LocalTime.MIDNIGHT
        if (token == "полудня") return LocalTime.NOON
        val (hour, minute) = when {
            ':' in token -> token.split(':').let { it[0].toInt() to it[1].toInt() }
            token == "часу" || token == "часа" -> 1 to 0
            token in genitiveHours -> genitiveHours.indexOf(token) to 0
            else -> RussianVoiceParser.numeric(token) to 0
        }
        val adjusted = RussianVoiceParser.hourOf(hour, suffix)
        return if (adjusted in 0..23 && minute in 0..59) LocalTime.of(adjusted, minute) else null
    }
}
