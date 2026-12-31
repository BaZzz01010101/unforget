package io.github.bazzz01010101.unforget

import android.app.Notification
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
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

    @Test fun onlyTheGroupLaunchesFullScreenAndChildrenKeepDistinctActions() {
        val alarms = ReminderAlarms(context)
        val records = listOf(91, 92, 93).map { Reminder(it, "Test $it", 1000, 1000, fired = true) }
        val group = alarms.summary(records, alert = true)
        assertTrue(group.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, group.groupAlertBehavior)
        if (android.os.Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()) {
            assertNotNull(group.fullScreenIntent)
        }
        assertNull(alarms.summary(records.drop(1)).fullScreenIntent)
        val children = records.map { alarms.notice(it, grouped = true) }
        assertEquals(3, children.map { it.contentIntent }.distinct().size)
        assertEquals(3, children.map { it.deleteIntent }.distinct().size)
        children.forEach {
            assertEquals(group.group, it.group)
            assertEquals(Notification.GROUP_ALERT_SUMMARY, it.groupAlertBehavior)
            assertNull(it.fullScreenIntent)
            assertNotNull(it.bigContentView)
        }
        assertNull(alarms.notice(records.last()).group)
    }

    @Test fun selectingAPageUpdatesTheCounterAndActionTarget() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val header = context.toolbar()
            val selection = mutableListOf<Int>()
            val pager = context.alertCarousel(header, 3, 1,
                page = { View(context) }, moving = {}, selected = { selection.add(it) })
            val count = header.getChildAt(0) as android.widget.TextView
            assertEquals("2/3", count.text.toString())
            pager.setCurrentItem(2, false)
            assertEquals("3/3", count.text.toString())
            pager.setCurrentItem(0, false)
            assertEquals("1/3", count.text.toString())
            assertEquals(listOf(2, 0), selection)
        }
    }

    @Test fun fiveMinuteRepeatsHideBothSnoozesButKeepFinish() {
        val now = System.currentTimeMillis()
        val reminder = Reminder(2147483645, "Test", now, now, fired = true,
            recurrence = Recurrence(Frequency.MINUTES, 5))
        val notice = ReminderAlarms(context).notice(reminder)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (controls in listOf(notice.bigContentView, notice.headsUpContentView)) {
                val view = controls.apply(context, FrameLayout(context))
                assertEquals(View.GONE, view.findViewById<View>(R.id.notice_first).visibility)
                assertEquals(View.GONE, view.findViewById<View>(R.id.notice_second).visibility)
                assertEquals(View.VISIBLE, view.findViewById<View>(R.id.notice_finish).visibility)
            }
        }
    }

    @Test fun onlyResolvedServiceStartsSuppressTheFallback() {
        val reminder = Reminder(73, "Test", 1000, 1000, fired = true)
        fun request(start: (Intent) -> ComponentName?) = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent) = start(service)
        }.requestAlertService(reminder)

        assertFalse(request { null })
        assertFalse(AlertHandoff.finish(context, reminder.id, reminder.revision))
        assertFalse(request { throw SecurityException() })
        assertFalse(AlertHandoff.finish(context, reminder.id, reminder.revision))
        assertFalse(request { throw IllegalStateException() })
        assertTrue(request {
            assertEquals(reminder.id, it.getIntExtra(EXTRA_ID, 0))
            assertEquals(reminder.revision, it.getLongExtra(EXTRA_REVISION, 0L))
            it.component
        })
        assertTrue(AlertHandoff.finish(context, reminder.id, reminder.revision))
    }

    @Test fun overlappingHandoffsReleaseOnlyTheirOwnWakeLocks() {
        AlertHandoff.begin(context, 41, 5)
        AlertHandoff.begin(context, 41, 6)
        assertTrue(AlertHandoff.finish(context, 41, 5))
        assertFalse(AlertHandoff.finish(context, 41, 5))
        assertTrue(AlertHandoff.finish(context, 41, 6))
    }

    @Test fun failedVibrationStillAttemptsAudio() = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        var triedAudio = false
        val prefs = Preferences(context)
        val sound = prefs.sound
        val vibration = prefs.vibration
        val failing = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == AUDIO_SERVICE) triedAudio = true
                throw SecurityException()
            }
        }
        try {
            prefs.sound = true
            prefs.vibration = true
            assertFalse(Ringer.start(failing, 72))
            assertTrue(triedAudio)
            assertEquals(0, Ringer.ringing)
        } finally {
            prefs.sound = sound
            prefs.vibration = vibration
        }
    }

    @Test fun aDelayedCommandCannotControlTheNextRetry() {
        val first = Reminder(42, "Test", 1000, 1000).fireIfDue(1000, 5)!!
        val retry = first.fireIfDue(first.nextAlertAt, 5)!!
        assertSame(first, first.currentSignal(first.revision))
        assertNull(retry.currentSignal(first.revision))
        assertNull(first.copy(fired = false).currentSignal(first.revision))
        assertSame(retry, retry.currentSignal(retry.revision))
    }
}
