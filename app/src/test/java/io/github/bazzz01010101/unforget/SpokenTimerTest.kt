package io.github.bazzz01010101.unforget

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class SpokenTimerTest {
    @Test fun explicitTimerCommandsOnly() {
        val ru = RussianVoiceParser
        for ((words, minutes) in mapOf("Поставь таймер на 5 минут" to 5, "таймер на полтора часа" to 90,
            "засеки полчаса" to 30, "запусти таймер на час и десять минут" to 70, "таймер на 12 часов" to 720,
            "таймер на 0 минут" to null, "таймер на 13 часов" to null, "напомни проверить таймер через час" to null,
            "таймер на 5 минут каждый день" to null)) assertEquals(words, minutes, ru.timerMinutes(words))
        assertEquals(5, EnglishVoiceParser.timerMinutes("Set a 5-minute timer"))
        assertEquals(70, EnglishVoiceParser.timerMinutes("Start a timer for an hour and ten minutes"))
        assertNull(EnglishVoiceParser.timerMinutes("Call me in 5 minutes"))
    }

    @Test fun colloquialTimes() {
        val now = ZonedDateTime.parse("2026-03-01T10:00Z")
        for ((words, time) in mapOf("через полтора часа" to "11:30", "через пару часов" to "12:00",
            "без пятнадцати восемь" to "19:45", "в половине шестого" to "17:30",
            "завтра без четверти восемь" to "07:45", "в без 5 девять вечера" to "20:55")) {
            val result = RussianVoiceParser.parse("$words позвонить", now, null)
            assertEquals(words, time, result.time.toString())
            assertEquals(words, "позвонить", result.title)
        }
    }
}
