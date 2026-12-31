package io.github.bazzz01010101.unforget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class AlertPagesTest {
    private val first = Reminder(1, "First", 1_000, 1_000).fireIfDue(1_000, 5)!!
    private val second = first.copy(id = 2, timer = true)

    @Test fun retriesKeepTheirPlaceAndNewAlertsAreAppended() {
        val retry = first.fireIfDue(first.nextAlertAt, 5)!!
        val third = first.copy(id = 3)
        val records = listOf(third, second, retry)
        assertEquals(listOf(retry, second, third), records.alertPages(listOf(1, 2)))
    }

    @Test fun onlyActiveUnansweredRemindersAppearOnce() {
        val records = listOf(first.archived(EventList.COMPLETED, 2_000), second,
            first.copy(id = 3).snooze(Instant.ofEpochMilli(2_000), 10),
            first.copy(id = 4, list = EventList.TRASH))
        assertEquals(listOf(second), records.alertPages(listOf(1, 2, 3, 4)))
        assertEquals(emptyList<Reminder>(), records.drop(2).alertPages(listOf(1, 2)))
    }
}
