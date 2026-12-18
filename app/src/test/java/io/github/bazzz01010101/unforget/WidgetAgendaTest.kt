package io.github.bazzz01010101.unforget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetAgendaTest {
    private fun event(id: Int, alert: Long, list: EventList = EventList.ACTIVE) =
        Reminder(id, "Event $id", eventAt = id * 1_000L, nextAlertAt = alert, list = list)

    @Test fun excludesArchivedEventsFromTheSaveSnapshot() {
        val archived = listOf(event(1, 1, EventList.COMPLETED), event(2, 2, EventList.TRASH))
        assertTrue(archived.widgetAgenda().isEmpty())
        val reminder = event(3, 10)
        assertEquals(listOf(reminder), (archived + reminder).widgetAgenda())
    }

    @Test fun earliestAlertsWinWithStableTiesEvenAcrossTheCutoff() {
        val events = listOf(event(1, 90), event(2, 20), event(3, 20), event(4, 20), event(5, 10), event(6, 20))
        assertEquals(listOf(5, 2, 3), events.widgetAgenda().map { it.id })
    }

    @Test fun largeSnapshotsMatchTheFullSort() {
        val events = (1..5_000).map { event(it, (it * 127L) % 754) }
        assertEquals(events.sortedBy { it.nextAlertAt }.take(3), events.widgetAgenda())
    }
}
