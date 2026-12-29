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
    private val ones = small.slice(1..9).joinToString("|")
    val count = """(?:\d{1,4}|(?:${tens.joinToString("|")})(?:[ -](?:$ones))?|${small.joinToString("|")})"""
    val day = """(?:\d{1,2}(?:st|nd|rd|th)?|(?:twenty|thirty)[ -](?:${ordinal.take(9).joinToString("|")})|${ordinal.joinToString("|")}|thirtieth|$count)"""
    val weekdays = DayOfWeek.entries.joinToString("|") { it.name.lowercase() }
    fun weekday(name: String) = DayOfWeek.valueOf(name.lowercase().removeSuffix("s").uppercase())

    private const val meridiem = """[ap](?:[.,]\s*)?m\.?"""
    private const val suffix = """(?:$meridiem|in the (?:morning|afternoon|evening)|at night)"""
    private val minuteWords = """(?:(?:oh|zero) (?:$ones)|(?:twenty|thirty|forty|fifty)(?:[ -](?:$ones))?|${small.slice(10..19).joinToString("|")})"""
    private val fraction = """(?:half past|(?:a )?quarter (?:past|to))"""
    private val tail = """(?:\s*o['’]clock)?"""
    val clock = """(?:midnight|noon|(?:$fraction )?$count(?::\d\d| $minuteWords)?$tail(?:[,:]?\s*$suffix)?)"""
    private val clockParts = words("""(?:($fraction) )?($count)(?::(\d\d)| ($minuteWords))?$tail(?:[,:]?\s*($suffix))?""")
    data class Time(val value: LocalTime, val fixed: Boolean, val morning: Boolean)
    fun time(value: String, period: String = ""): Time? {
        val token = value.lowercase()
        if (token == "noon") return Time(LocalTime.NOON, true, false)
        if (token == "midnight") return Time(LocalTime.MIDNIGHT, true, true)
        val (prefix, h, m, spoken, part) = clockParts.matchEntire(token)?.destructured ?: return null
        val qualifier = part.ifEmpty { period }.replace(Regex("""[.,]\s*"""), "")
        val night = qualifier.endsWith("night")
        val am = qualifier == "am" || qualifier.endsWith("morning")
        val pm = qualifier == "pm" || qualifier.endsWith("afternoon") || qualifier.endsWith("evening")
        // TinyASR sometimes joins the digits in "1:05 PM". Without AM/PM these could be a quantity.
        val compact = h.length in 3..4 && h.all(Char::isDigit) && qualifier in setOf("am", "pm")
        if ((compact || prefix.isNotEmpty()) && (m.isNotEmpty() || spoken.isNotEmpty())) return null
        val hour = if (compact) h.dropLast(2).toInt() else number(h)
        val minutes = when {
            compact -> h.takeLast(2).toInt()
            prefix == "half past" -> 30
            prefix.isNotEmpty() -> 15
            spoken.isNotEmpty() -> number(spoken)
            else -> m.toIntOrNull() ?: 0
        }
        if (hour > 23 || minutes > 59 || (qualifier in setOf("am", "pm") && hour !in 1..12)) return null
        val adjusted = when {
            // "Quarter to twelve in the morning" describes 11:45. Explicit 12 AM means midnight.
            hour == 12 && prefix.endsWith(" to") && qualifier.endsWith("morning") -> 12
            (am || night) && hour == 12 -> 0
            hour in 1..11 && (pm || night && hour >= 6) -> hour + 12
            else -> hour
        }
        val time = if (prefix.endsWith(" to")) LocalTime.of(adjusted, 0).minusMinutes(15)
            else LocalTime.of(adjusted, minutes)
        return Time(time, qualifier.isNotEmpty() || hour !in 1..11, am || night)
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
    private val hours = """(?:an|$count) hours?"""
    private val minutes = """(?:a|$count) minutes?"""
    private val combined = """$hours (?:and )?$minutes"""
    private val components = Regex("""($hours) (?:and )?($minutes)""")
    private val span = """(?:$combined|an hour and a half|a couple of hours|half an hour|(?:an?|$count)\s+(?:minutes?|hours?|days?|weeks?|months?|years?))"""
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
        components.matchEntire(value)?.let {
            val hours = interval(it.groupValues[1]) ?: return null
            val minutes = interval(it.groupValues[2]) ?: return null
            return SpokenInterval(minutes = hours.minutes + minutes.minutes)
        }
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
        val today = now.toLocalDate()
        if (ambiguousDate.containsMatchIn(input)) return Draft(input)
        val schedule = EnglishPhrase(input)
        val beforeRepeat = schedule.text
        val repeat = EnglishRepeatSpeech.find(schedule, today, waking)
        // Do not turn an unsupported recurring request into a one-off alert.
        if (repeat == null && schedule.text != beforeRepeat) return Draft(input)
        val list = parseAlertList(schedule.text, alertVerb, alertSeparator, ::alertPart)
        val phrase = if (list == null) schedule else EnglishPhrase(list.first)
        val lead = phrase.take(warning)?.let { interval(it.groupValues[1]) ?: return Draft(input) }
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
        val draft = resolveDraft(phrase.title(), target, time, now, repeat, lead, hit?.morning == true || period == "morning")
        return if (list == null) draft else draft.withAlerts(list.second, now.zone)
    }
}
