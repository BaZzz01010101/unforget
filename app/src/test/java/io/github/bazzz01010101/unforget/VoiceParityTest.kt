package io.github.bazzz01010101.unforget

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class VoiceParityTest {
    private val now = ZonedDateTime.parse("2026-12-09T21:52+01:00[Europe/Madrid]")
    private fun parse(text: String) = EnglishVoiceParser.parse(text, now, null)

    @Test fun equivalentSchedules() {
        for ((en, ru) in listOf(
            "Call at 10:05" to "Позвонить в 10:05",
            "Call tomorrow at six" to "Завтра в шесть позвонить",
            "Call in two months at 10" to "Через два месяца в 10 позвонить",
            "Call on weekdays at 18" to "По будням в 18 позвонить",
            "Call on Mondays and Fridays at 9" to "По понедельникам и пятницам в 9 позвонить",
            "Call every two weeks on Saturday at 10" to "Каждые 2 недели в субботу в 10 позвонить",
            "Call every 3 days at 10" to "Каждые 3 дня в 10 позвонить",
            "Call every year on March 5 at noon" to "Каждый год 5 марта в 12 позвонить",
            "Call every two hours from 8 AM to 6 PM" to "Каждые два часа с восьми утра до шести вечера Call",
            "Call every thirty minutes from nine to eleven" to "Каждые тридцать минут с девяти до одиннадцати Call",
            "Call every hour from 22 to 23" to "Каждый час с двадцати двух до двадцати трёх Call",
            "Call every two hours from 9 PM to 1 AM" to "Каждые два часа с 21 до 1 ночи позвонить",
            "Call on the first Monday of every month at 10" to "В первый понедельник месяца в 10 позвонить",
            "Call on the 15th of each month at 10" to "Каждое 15 число в 10 позвонить",
            "Call on the second-to-last working day of every month at 10" to "В предпоследний рабочий день месяца в 10 позвонить"
        )) {
            assertEquals(en, RussianVoiceParser.parse(ru, now, null).copy(title = "Call"), parse(en))
        }
    }

    @Test fun monthlyAndIntradayRules() {
        val bill = parse("Check invoices on the second-to-last working day of every month at 10")
        assertEquals("Check invoices", bill.title)
        assertEquals(LocalDate.of(2026, 12, 30), bill.date)
        assertEquals(Recurrence.LAST_TWO_WORKDAYS, parse("Call on the last two working days of the month at 10").recurrence)
        assertEquals(Recurrence.LAST, parse("Call on the last day of the month at noon").recurrence)
        assertEquals(Recurrence.PENULTIMATE, parse("Call on the penultimate day of the month at noon").recurrence)
        assertEquals(LocalTime.of(23, 0), parse("Drink water every two hours from 9 PM to 1 AM").time)
        assertEquals(30, parse("Drink water every half hour").recurrence.interval)
        assertEquals("Call", parse("Call every other Friday at 10").title)
    }
}
