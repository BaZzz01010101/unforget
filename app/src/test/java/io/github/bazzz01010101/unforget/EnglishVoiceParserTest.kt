package io.github.bazzz01010101.unforget

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class EnglishVoiceParserTest {
    private val now = ZonedDateTime.parse("2026-12-09T21:52:00+01:00[Europe/Madrid]")
    private val today = now.toLocalDate()
    private fun parse(text: String, clock: ZonedDateTime = now, default: LocalTime? = null) =
        EnglishVoiceParser.parse(text, clock, default)

    @Test fun ambiguousHoursUseTheNextSlotUnlessADateIsNamed() {
        assertEquals(Draft("Watch a movie", today, LocalTime.of(22, 5)), parse("Watch a movie at 10:05"))
        assertEquals(Draft("Call", today.plusDays(1), LocalTime.of(10, 0)), parse("Call at ten", now.withHour(23)))
        assertEquals(Draft("Call", today.plusDays(1), LocalTime.of(6, 0), checkMorning = true), parse("Call tomorrow at six"))
        assertFalse(parse("Call tomorrow at 6 AM").checkMorning)
        assertEquals(LocalTime.NOON, parse("Call at 12 pm").time)
        assertEquals(LocalTime.MIDNIGHT, parse("Call tomorrow at 12 a.m.").time)
        assertEquals(LocalTime.of(18, 30), parse("Call at half past six in the evening").time)
        assertEquals(LocalTime.of(19, 0), parse("Call tomorrow evening at seven").time)
    }

    @Test fun oneAlertAndAnUnmodifiedTitle() {
        assertEquals(Draft("Meeting", LocalDate.of(2028, 1, 21), LocalTime.of(13, 15), 1440),
            parse("Meeting on January 21, 2028 at 1:15 PM, remind me a day before"))
        assertEquals("buy 2 tickets", parse("Remind me to buy 2 tickets in fifteen minutes").title)
        assertEquals(Draft("Buy 2 tickets"), parse("Buy 2 tickets", default = LocalTime.NOON))
        assertEquals(Draft("Call", today.plusDays(1), LocalTime.NOON), parse("Call tomorrow", default = LocalTime.NOON))
        assertNull(parse("Call on 01/02/2027 at 9").date)
        assertNull(parse("Call on February 31 at 9").date)
        assertEquals(LocalDate.of(2028, 3, 5), parse("Call on the fifth of March 2028 at noon").date)
        assertEquals(LocalDate.of(2028, 3, 5), parse("Call on 2028-03-05 at noon").date)
    }

    @Test fun relativeDatesAndAdvanceIntervals() {
        assertEquals(Draft("Renew insurance", today.plusMonths(2), LocalTime.of(10, 0)),
            parse("Renew insurance in two months at 10"))
        assertEquals(now.plusMinutes(15).toLocalTime(), parse("Check mail in 15 minutes").time)
        assertEquals(today.plusWeeks(2), parse("Call in two weeks").date)
        assertEquals(today.plusYears(3), parse("Call in three years").date)
        assertEquals(30L, parse("Meeting on Tuesday at 1 pm, remind me half an hour before").advanceMinutes)
        assertEquals(today.plusDays(1), parse("Call on Thursday at 10").date)
    }

    @Test fun monthlyTimesAndQuantitiesStaySeparate() {
        val monthly = parse("Buy 2 tickets every month at 10")
        assertEquals("Buy 2 tickets", monthly.title)
        assertEquals(LocalTime.of(10, 0), monthly.time)
        assertEquals(today, monthly.anchorDate)
        assertEquals(today.plusMonths(1), monthly.date)
        assertEquals(LocalTime.of(10, 0), parse("Call every month at 10").time)
        assertEquals(15, parse("Call every month on the 15th at 10").date?.dayOfMonth)
    }

    @Test fun malformedRulesLeaveTheOriginalForManualReview() {
        for (text in listOf("Call every 99 weeks at 10", "Call every 0 hours", "Call every 32nd at noon",
            "Call every hour from 30 to 32", "Call in zero minutes", "Call every month on the 35th")) {
            assertEquals(text, Draft(text), parse(text))
        }
    }

    @Test fun calendarOffsetsCrossLeapDaysAndClockChanges() {
        val leap = ZonedDateTime.parse("2028-01-31T12:00+01:00[Europe/Madrid]")
        assertEquals(LocalDate.of(2028, 2, 29), parse("Call in one month", leap).date)
        val spring = ZonedDateTime.parse("2027-03-27T12:00+01:00[Europe/Madrid]")
        assertEquals(LocalTime.NOON, parse("Call in a day", spring).time)
        assertEquals(23 * 60L, parse("Call tomorrow at noon, remind me a day before", spring).advanceMinutes)
    }

    @Test fun explicitNightAndBiweeklyStart() {
        assertEquals(LocalTime.MIDNIGHT, parse("Call tomorrow at 12 at night").time)
        assertEquals(LocalTime.MIDNIGHT, parse("Call tomorrow at 12 tonight").time)
        val next = parse("Call every other Monday at 10")
        assertEquals(today.plusDays(5), next.date)
        assertEquals(2, next.recurrence.interval)
        assertEquals(next, RussianVoiceParser.parse("Каждые 2 недели в понедельник в 10 Call", now, null))
    }
}
