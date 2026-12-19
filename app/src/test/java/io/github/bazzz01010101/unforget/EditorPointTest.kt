package io.github.bazzz01010101.unforget

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class EditorPointTest {
    @Test fun warningRetainsTheSecondOccurrenceOfAnOverlappingTime() {
        val event = LocalDate.of(2027, 10, 31).atTime(3, 15).atZone(zone)
        val signal = event.minusMinutes(30)
        assertEquals(signal, EditorPoint(signal).at(zone))
        assertNull(EditorPoint(LocalDate.of(2027, 3, 28), LocalTime.of(2, 30)).at(zone))
    }

    private val zone = ZoneId.of("Europe/Madrid")
    private val picked = EditorPoint(LocalDate.of(2026, 12, 12), LocalTime.of(18, 30))

    @Test fun eitherPointCanSupplyMissingParts() {
        assertEquals(picked, EditorPoint().fillFrom(picked))
        val partial = EditorPoint(time = LocalTime.NOON)
        assertEquals(picked.copy(time = LocalTime.NOON), partial.fillFrom(picked))
        assertEquals(EditorPoint(), EditorPoint().fillFrom(partial))
        assertEquals(picked, picked.fillFrom(picked.copy(time = LocalTime.NOON)))
    }

    @Test fun copyingACompletePointPreservesTheOverlapOffset() {
        val second = LocalDate.of(2027, 10, 31).atTime(2, 30).atZone(zone).withLaterOffsetAtOverlap()
        assertEquals(second, EditorPoint().fillFrom(EditorPoint(second)).at(zone))
        assertEquals(second, EditorPoint(second).fillFrom(picked).at(zone))
    }

    @Test fun movingTheEventCanFixAnInvalidSignalButPreservesValidLeads() {
        val signal = picked.copy(time = LocalTime.of(19, 0))
        val moved = picked.copy(time = LocalTime.of(20, 0))
        assertEquals(signal, signal.afterEventEdit(moved, -30, zone))
        assertEquals(signal, signal.afterEventEdit(moved, MAX_ADVANCE_MINUTES + 1L, zone))
        val rescheduled = signal.afterEventEdit(moved, 30, zone)
        assertEquals(LocalTime.of(19, 30), rescheduled.time)
    }

    @Test fun rotatingTheEditorKeepsInvalidDraftIntervalsCorrectable() {
        val excessive = AlertRule(MAX_ADVANCE_MINUTES + 1L)
        val clock = AlertRule(clock = LocalTime.NOON, days = 1)
        assertEquals(excessive, restoreDraftAlert(excessive.encode()))
        assertEquals(clock, restoreDraftAlert(clock.encode()))
        assertTrue(runCatching { AlertRule.decode(excessive.encode()) }.isFailure)
    }

    @Test fun openingAnAllDayRepeatDoesNotRestrictItToWakingHours() {
        for (unit in listOf(Frequency.MINUTES, Frequency.HOURS)) {
            val rule = Recurrence(unit)
            assertEquals(DayWindow(0, 1440), rule.editorHours(DayWindow.WAKING))
        }
        assertEquals(DayWindow.WAKING, Recurrence.ONCE.editorHours(DayWindow.WAKING))
    }

    @Test fun missingFieldsHaveSpecificWarnings() {
        assertEquals(R.string.event_date_required, picked.copy(date = null).missingHint(true))
        assertEquals(R.string.signal_date_required, picked.copy(date = null).missingHint(false))
        assertEquals(R.string.event_required, picked.copy(time = null).missingHint(true))
        assertEquals(R.string.signal_required, picked.copy(time = null).missingHint(false))
        val gap = EditorPoint(LocalDate.of(2027, 3, 28), LocalTime.of(2, 30))
        assertNull(gap.at(zone))
        assertEquals(R.string.time_gap, gap.missingHint(true))
    }

    @Test fun conflictsCanBeCorrectedAndEqualTimesAreValid() {
        val event = requireNotNull(picked.at(zone))
        val now = event.minusHours(1).toInstant()
        assertNotNull(timingHint(event, event.plusMinutes(1), now))
        assertNotNull(timingHint(event, event.minusHours(1), now))
        assertNull(timingHint(event, event, now))
        assertNull(timingHint(event, event.minusMinutes(15), now))
    }
}
