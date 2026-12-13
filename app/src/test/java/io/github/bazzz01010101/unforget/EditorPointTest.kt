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

    @Test fun conflictsCanBeCorrectedAndEqualTimesAreValid() {
        val event = requireNotNull(picked.at(zone))
        val now = event.minusHours(1).toInstant()
        assertNotNull(timingHint(event, event.plusMinutes(1), now))
        assertNotNull(timingHint(event, event.minusHours(1), now))
        assertNull(timingHint(event, event, now))
        assertNull(timingHint(event, event.minusMinutes(15), now))
    }
}
