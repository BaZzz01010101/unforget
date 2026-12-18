package io.github.bazzz01010101.unforget

import android.app.Notification
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AlertRoutingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun alarmCannotClearTheEditorAboveListDetails() {
        val details = AlertActivity.intent(context, 1, fromList = true)
        val alarm = AlertActivity.intent(context, 1)
        val manager = context.packageManager
        assertNotEquals(details.component, alarm.component)
        assertNotEquals(details.resolveActivityInfo(manager, 0)!!.taskAffinity,
            alarm.resolveActivityInfo(manager, 0)!!.taskAffinity)
        assertTrue(alarm.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(0, details.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test fun serviceUpdatesDoNotAlertAgain() {
        val reminder = Reminder(2147483646, "Test", 1000, 1000, fired = true)
        val alarms = ReminderAlarms(context)
        assertTrue(alarms.notice(reminder).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertNull(alarms.notice(reminder, refresh = true).fullScreenIntent)
    }

    @Test fun onlyResolvedServiceStartsSuppressTheFallback() {
        val reminder = Reminder(73, "Test", 1000, 1000, fired = true)
        fun request(start: (Intent) -> ComponentName?) = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent) = start(service)
        }.requestAlertService(reminder)

        assertFalse(request { null })
        assertFalse(request { throw SecurityException() })
        assertFalse(request { throw IllegalStateException() })
        assertTrue(request {
            assertEquals(reminder.id, it.getIntExtra(EXTRA_ID, 0))
            assertEquals(reminder.revision, it.getLongExtra(EXTRA_REVISION, 0L))
            it.component
        })
    }
}
