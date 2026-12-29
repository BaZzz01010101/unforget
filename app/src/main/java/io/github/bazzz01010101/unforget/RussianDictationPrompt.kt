package io.github.bazzz01010101.unforget

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.MonthDay
import java.time.temporal.TemporalAdjusters
import java.time.ZonedDateTime

/** An independent answer key for dictation prompts, resolved at dictation time. */
internal class DictationPrompt(line: String, private val language: String = "ru") {
    private val fields = line.split('|').also { require(it.size == 6) }
    val phrase = fields.first()

    private fun expected(now: ZonedDateTime): Map<String, String> {
        val value = fields[3]
        val date = when (val day = fields[2]) {
            "timer" -> return mapOf("timerMinutes" to value)
            "month" -> calendar(value.toInt(), value.toInt(), null, now.toLocalDate())
            "minutes" -> now.plusMinutes(value.toLong()).toLocalDate()
            else -> when {
                day.startsWith("+") -> now.toLocalDate().plusDays(day.toLong())
                '-' in day -> {
                    val md = MonthDay.parse("--$day")
                    generateSequence(now.year) { it + 1 }.filter(md::isValidYear)
                        .map(md::atYear).first { !it.isBefore(now.toLocalDate()) }
                }
                else -> {
                    val next = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(day)))
                    if (next == now.toLocalDate() && !LocalTime.parse(value).isAfter(now.toLocalTime()))
                        next.plusWeeks(1) else next
                }
            }
        }
        val time = when (fields[2]) {
            "month" -> "15:00"
            "minutes" -> now.plusMinutes(value.toLong()).toLocalTime().withNano(0).toString()
            else -> value
        }
        return mapOf("title" to fields[1], "date" to date.toString(), "time" to time,
            "alerts" to fields[4], "repeat" to fields[5])
    }

    fun evaluate(text: String, now: ZonedDateTime, default: LocalTime?, waking: DayWindow, pause: Int): JSONObject {
        val expected = expected(now)
        val parser = parserFor(language)
        val actual = JSONObject()
        try {
            val timer = parser.timerMinutes(text)
            if (timer != null) actual.put("timerMinutes", timer.toString())
            else {
                val draft = parser.parse(text, now, default, waking)
                val r = draft.recurrence
                val alerts = if (draft.alerts.isEmpty()) draft.advanceMinutes.takeIf { it != 0L }?.toString().orEmpty()
                    else draft.alerts.map { it.encode() }.sorted().joinToString(",")
                actual.put("title", draft.title).put("date", draft.date?.toString() ?: "")
                    .put("time", draft.time?.toString() ?: "").put("alerts", alerts)
                    .put("repeat", r.frequency.name + if (r.interval == 1) "" else ":" + r.interval)
                    .put("recurrence", r.encode()).put("advanceMinutes", draft.advanceMinutes)
                    .put("anchor", draft.anchorDate?.toString()).put("checkMorning", draft.checkMorning)
            }
        } catch (e: Exception) {
            actual.put("error", e.javaClass.simpleName)
        }
        fun normalize(s: String) = s.lowercase().replace('ё', 'е').trim(' ', '.', ',', '!', '?')
        val differences = expected.keys.filter {
            val observed = actual.optString(it)
            if (it == "title") normalize(expected.getValue(it)) != normalize(observed)
            else !actual.has(it) || expected[it] != observed
        }
        return JSONObject().put("prompt", phrase).put("transcript", text)
            .put("expected", JSONObject(expected)).put("actual", actual)
            .put("differences", JSONArray(differences)).put("at", now.toString())
            .put("language", language).put("pauseMs", pause).put("version", BuildConfig.VERSION_NAME)
            .put("model", "en-ru-uk.tzf@7a22af6ecb5b28aab96afb92be6b528b079a4d7d")
            .put("defaultTime", default?.toString() ?: JSONObject.NULL)
            .put("wakeStart", waking.start).put("wakeEnd", waking.end)
    }
}
