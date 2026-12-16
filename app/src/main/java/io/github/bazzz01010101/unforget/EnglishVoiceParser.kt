package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Consume only recognized scheduling fragments, keeping the spelling of the remaining title. */
internal class EnglishPhrase(input: String) {
    var text = input.trim()
        private set

    fun take(pattern: Regex): MatchResult? = pattern.find(text)?.also { remove(it) }
    fun remove(match: MatchResult) {
        text = text.replaceRange(match.range, " ")
    }

    fun title() = text.trim(' ', ',', '.', ':', '-', '—')
        .replace(Regex("""^(?:please\s+)?remind me(?:\s+to)?\s+""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s{2,}"""), " ").trim(' ', ',', '.', ':', '-', '—')
}

internal object EnglishWords {
    private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
    private val ordinal = "first second third fourth fifth sixth seventh eighth ninth tenth eleventh twelfth thirteenth fourteenth fifteenth sixteenth seventeenth eighteenth nineteenth twentieth".split(' ')
    private val names = buildMap {
        small.forEachIndexed { index, name -> put(name, index) }
        tens.forEachIndexed { index, name -> put(name, 20 + 10 * index) }
        ordinal.forEachIndexed { index, name -> put(name, index + 1) }
        put("thirtieth", 30)
    }
    fun number(word: String): Int = word.lowercase().split(' ', '-').sumOf {
        names[it] ?: it.takeWhile(Char::isDigit).toIntOrNull() ?: 0
    }

    fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)
    val count = """(?:\d{1,4}|(?:${tens.joinToString("|")})(?:[ -](?:${small.slice(1..9).joinToString("|")}))?|${small.joinToString("|")})"""
    val day = """(?:\d{1,2}(?:st|nd|rd|th)?|(?:twenty|thirty)[ -](?:${ordinal.take(9).joinToString("|")})|${ordinal.joinToString("|")}|thirtieth|$count)"""
    val weekdays = DayOfWeek.entries.joinToString("|") { it.name.lowercase() }
    fun weekday(name: String) = DayOfWeek.valueOf(name.lowercase().removeSuffix("s").uppercase())

    private const val suffix = """(?:a\.?m\.?|p\.?m\.?|in the (?:morning|afternoon|evening)|at night)"""
    val clock = """(?:midnight|noon|(?:(?:half|quarter) past )?$count(?::\d\d)?(?:\s*o['’]clock)?(?:\s*$suffix)?)"""
    private val clockParts = words("""(?:(half|quarter) past )?($count)(?::(\d\d))?(?:\s*o['’]clock)?(?:\s*($suffix))?""")
    data class Time(val value: LocalTime, val fixed: Boolean, val morning: Boolean)
    fun time(value: String, period: String = ""): Time? {
        val token = value.lowercase()
        if (token == "noon") return Time(LocalTime.NOON, true, false)
        if (token == "midnight") return Time(LocalTime.MIDNIGHT, true, true)
        val (fraction, h, m, part) = clockParts.matchEntire(token)?.destructured ?: return null
        val qualifier = part.ifEmpty { period }.replace(".", "")
        val night = qualifier.endsWith("night")
        val am = qualifier == "am" || qualifier.endsWith("morning")
        val pm = qualifier == "pm" || qualifier.endsWith("afternoon") || qualifier.endsWith("evening")
        val hour = number(h)
        val minutes = when (fraction) { "half" -> 30; "quarter" -> 15; else -> m.toIntOrNull() ?: 0 }
        if (hour > 23 || minutes > 59 || (qualifier in setOf("am", "pm") && hour !in 1..12)) return null
        val adjusted = when {
            (am || night) && hour == 12 -> 0
            hour in 1..11 && (pm || night && hour >= 6) -> hour + 12
            else -> hour
        }
        return Time(LocalTime.of(adjusted, minutes), qualifier.isNotEmpty() || hour !in 1..11,
            am || night)
    }
}

internal object EnglishVoiceParser : VoiceParser {
    private val months = Month.entries.flatMap { month ->
        listOf(TextStyle.FULL, TextStyle.SHORT).map { month.getDisplayName(it, Locale.ENGLISH).lowercase() to month.value }
    }.toMap()
    private val month = months.keys.joinToString("|")
    private val day = EnglishWords.day
    private val count = EnglishWords.count
    private val date = EnglishWords.words("""(?:on\s+)?(?:(?:($month)\s+(?:the\s+)?($day)|(?:the\s+)?($day)\s+(?:of\s+)?($month))(?:,?\s+(\d{4}))?|(\d{4})-(\d\d)-(\d\d))""")
    private val dateWord = EnglishWords.words("""(?:the )?(day after tomorrow|today|tomorrow)""")
    private val weekday = EnglishWords.words("""(?:on |next |this )?(${EnglishWords.weekdays})""")
    private val part = EnglishWords.words("""(?:in the |this )?(morning|afternoon|evening|tonight)""")
    private val span = """(?:an hour and a half|a couple of hours|half an hour|(?:an?|$count)\s+(?:minutes?|hours?|days?|weeks?|months?|years?))"""
    private val timerCommand = Regex("""(?:(?:set|start|run|create) )?(?:(?:a |the )?timer (?:for )?($span)(?: (?:and )?($span))?|(?:a |an )?($span) timer)""")
    override fun timerMinutes(input: String): Int? {
        val phrase = input.lowercase().trim().trimEnd('.', '!', '?').removePrefix("please ").removeSuffix(" please")
            .replace(Regex("""\s+"""), " ").replace(Regex("""-(?=minute|hour)"""), " ")
        val parts = timerCommand.matchEntire(phrase)?.groupValues?.drop(1) ?: return null
        val minutes = parts.filter(String::isNotEmpty).sumOf { interval(it)?.minutes?.takeIf { n -> n > 0 } ?: return null }
        return minutes.takeIf { it in 1..720 }?.toInt()
    }

    private val warning = EnglishWords.words("""(?:remind me |notify me |alert me )?($span)\s+(?:before|early|in advance|earlier)""")
    private val offset = EnglishWords.words("""in\s+($span)|($span)\s+from now""")
    private val at = EnglishWords.words("""(?:at|by)\s+(${EnglishWords.clock})|(\d{1,2}:\d\d(?:\s*[ap]\.?m\.?)?|$count\s*[ap]\.?m\.?|noon|midnight)""")
    private val ambiguousDate = Regex("""(?<![\d-])\d{1,2}[./-]\d{1,2}(?:[./-]\d{2,4})?\b""")

    private fun interval(text: String): SpokenInterval? {
        val value = text.lowercase()
        if (value == "an hour and a half") return SpokenInterval(minutes = 90)
        if (value == "a couple of hours") return SpokenInterval(minutes = 120)
        if (value == "half an hour") return SpokenInterval(minutes = 30)
        val count = value.substringBeforeLast(' ')
        val amount = if (count == "a" || count == "an") 1L else EnglishWords.number(count).toLong()
        if (amount == 0L) return null
        return when (value.substringAfterLast(' ').removeSuffix("s")) {
            "year" -> SpokenInterval(months = amount * 12)
            "month" -> SpokenInterval(months = amount)
            "week" -> SpokenInterval(weeks = amount)
            "day" -> SpokenInterval(days = amount)
            "hour" -> SpokenInterval(minutes = amount * 60)
            else -> SpokenInterval(minutes = amount)
        }
    }

    private val alertVerb = Regex("""\b(?:remind me|notify me|alert me)\s+""", RegexOption.IGNORE_CASE)
    private val alertSeparator = Regex("""\s*,\s*(?:and\s+)?|\s+and\s+(?!a half)""", RegexOption.IGNORE_CASE)
    private val dayClock = Regex("""(?:the )?(day before|evening before|morning of|same day) at (${EnglishWords.clock})""")

    private fun alertPart(text: String): AlertRule? {
        if (text == "at the event") return AlertRule()
        val previous = dayClock.matchEntire(text)
        if (previous != null) {
            val (day, token) = previous.destructured
            val clock = EnglishWords.time(token, if (day == "evening before") "evening" else "") ?: return null
            return AlertRule(clock = clock.value, days = if (day.endsWith("before")) 1 else 0)
        }
        val span = warning.matchEntire(text)?.groupValues?.get(1) ?: return null
        return interval(span)?.alertRule()
    }

    override fun parse(input: String, now: ZonedDateTime, defaultTime: LocalTime?, waking: DayWindow): Draft {
        val list = parseAlertList(input, alertVerb, alertSeparator, ::alertPart)
        if (list != null) return parseSingle(list.first, now, defaultTime, waking).withAlerts(list.second, now.zone)
        return parseSingle(input, now, defaultTime, waking)
    }

    private fun parseSingle(input: String, now: ZonedDateTime, defaultTime: LocalTime?, waking: DayWindow): Draft {
        val phrase = EnglishPhrase(input)
        val today = now.toLocalDate()
        if (ambiguousDate.containsMatchIn(input)) return Draft(input)
        val lead = phrase.take(warning)?.let { interval(it.groupValues[1]) ?: return Draft(input) }
        val beforeRepeat = phrase.text
        val repeat = EnglishRepeatSpeech.find(phrase, today, waking)
        // Do not turn an unsupported recurring request into a one-off alert.
        if (repeat == null && phrase.text != beforeRepeat) return Draft(input)
        val relative = phrase.take(offset)?.let {
            interval(it.groupValues[1].ifEmpty { it.groupValues[2] })?.shift(now, 1) ?: return Draft(input)
        }
        var target = relative?.toLocalDate()
        var namedWeekday = false
        var saidToday = false
        phrase.take(date)?.let {
            val (m1, d1, d2, m2, year, isoYear, isoMonth, isoDay) = it.destructured
            val monthNumber = isoMonth.toIntOrNull() ?: months.getValue((m1 + m2).lowercase())
            target = calendar(EnglishWords.number(d1 + d2 + isoDay), monthNumber,
                (year + isoYear).toIntOrNull(), today) ?: return Draft(input)
        } ?: phrase.take(dateWord)?.let {
            saidToday = it.groupValues[1].equals("today", true)
            target = today.plusDays(when (it.groupValues[1].lowercase()) {
                "today" -> 0L
                "tomorrow" -> 1L
                else -> 2L
            })
        } ?: phrase.take(weekday)?.let {
            namedWeekday = true
            val day = EnglishWords.weekday(it.groupValues[1])
            target = today.with(if (it.value.startsWith("next ", true)) TemporalAdjusters.next(day)
                else TemporalAdjusters.nextOrSame(day))
        }
        val period = phrase.take(part)?.groupValues?.get(1)?.lowercase().orEmpty()
            .ifEmpty { repeat?.period.orEmpty() }
        val hit = phrase.take(at)?.let {
            EnglishWords.time(it.groupValues[1].ifEmpty { it.groupValues[2] }, period) ?: return Draft(input)
        }
        var time = hit?.value ?: when (period) {
            "morning" -> LocalTime.of(9, 0)
            "afternoon" -> LocalTime.of(13, 0)
            "evening", "tonight" -> LocalTime.of(19, 0)
            "night" -> LocalTime.of(23, 0)
            else -> relative?.toLocalTime()?.withNano(0) ?: defaultTime.takeIf { target != null || repeat?.rule?.intraday == false }
        }
        if (repeat == null && time != null && (target == null || saidToday)) {
            val next = nextTime(time.hour, time.minute, hit?.fixed ?: true, now)
            if (!saidToday || next.toLocalDate() == today) {
                target = next.toLocalDate()
                time = next.toLocalTime()
            } else if (hit == null) time = null
        }
        if (namedWeekday && target == today && time != null && !today.atTime(time).atZone(now.zone).isAfter(now))
            target = today.plusWeeks(1)
        return resolveDraft(phrase.title(), target, time, now, repeat, lead, hit?.morning == true || period == "morning")
    }
}
