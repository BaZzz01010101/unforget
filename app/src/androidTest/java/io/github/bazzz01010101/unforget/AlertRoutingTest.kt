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
            val pager = AlertCarousel(context, header, 3, 1,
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

    @Test fun answerShrinksAndLiftsBeforeTheNeighborSlidesInAndExpands() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for ((count, removed) in listOf(2 to 0, 2 to 1, 3 to 0, 3 to 1, 3 to 2)) {
                val header = context.toolbar()
                val pager = AlertCarousel(context, header, count, removed,
                    page = { View(context) }, moving = {}, selected = {})
                pager.layout(0, 0, 480, 800)
                val counter = header.getChildAt(0) as android.widget.TextView
                val next = minOf(removed, count - 2)
                val panel = SnoozeLayer(View(context), removed, false) {}
                val side = if (removed == count - 1) -1 else 1
                // A detached pager has no window to populate its adapter for it.
                fun attach(index: Int): AlertCard {
                    val card = pager.adapter!!.instantiateItem(pager, index) as AlertCard
                    val left = pager.scrollX + (index - removed) * pager.width
                    card.layout(left, 0, left + pager.width, pager.height)
                    return card
                }
                val outgoing = attach(removed)
                val incoming = attach(removed + side)
                val slide = requireNotNull(pager.departure(panel))
                val start = incoming.x
                slide.currentPlayTime = 75
                assertTrue(outgoing.scaleX in 0.88f..0.94f)
                assertEquals(0f, outgoing.translationY, 0.01f)
                assertEquals(outgoing.scaleX, panel.scaleX, 0.001f)
                assertTrue(panel.alpha in 0.01f..0.99f)
                slide.currentPlayTime = 290
                assertEquals(0.88f, outgoing.scaleX, 0.001f)
                assertEquals(-188f, outgoing.translationY, 1f)
                assertEquals(1f, outgoing.alpha, 0.001f)
                assertEquals(0f, panel.alpha, 0.01f)
                slide.currentPlayTime = 400
                assertEquals(start, incoming.x, 0.01f)
                assertTrue(outgoing.alpha in 0.01f..0.99f)
                slide.currentPlayTime = 420
                assertTrue((incoming.x - start) * side < 0f)
                assertTrue(outgoing.alpha > 0f)
                slide.currentPlayTime = 550
                assertEquals(0f, outgoing.alpha, 0.001f)
                assertEquals(-752f, outgoing.translationY, 1f)
                assertTrue((incoming.x - pager.scrollX) * side in 1f..225f)
                assertEquals(outgoing.scaleX, incoming.scaleX, 0.001f)
                slide.currentPlayTime = 760
                assertEquals(pager.scrollX.toFloat(), incoming.x, 0.01f)
                assertTrue(incoming.scaleX in 0.89f..0.99f)
                slide.currentPlayTime = slide.duration
                assertEquals(1f, incoming.scaleX, 0.001f)
                assertEquals(1f, incoming.scaleY, 0.001f)
                if (count == 2) assertEquals(0f, counter.alpha, 0.01f)
                else assertEquals("${next + 1}/2", counter.text.toString())
            }
        }
    }

    @Test fun snoozeKeepsTheReminderVisibleAndOnlyCancelRestoresIt() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val stage = FrameLayout(context)
            val content = context.scroll(context.column().apply { minimumHeight = context.dp(176) })
            val card = AlertCard(content).apply { tag = 1 }
            val panel = View(context)
            val picker = SnoozeLayer(panel, 1, false) {}
            stage.addView(card)
            stage.addView(picker)
            fun layout(w: Int, h: Int) {
                val width = context.dp(w)
                val height = context.dp(h)
                stage.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                stage.layout(0, 0, width, height)
            }
            layout(400, 710)
            val dim = content.alpha
            assertTrue(dim in 0.5f..0.9f)
            assertTrue(content.y + content.height <= panel.top)
            layout(800, 280)
            assertTrue(content.x + content.width * (1f - content.scaleX) / 2 >= panel.right)
            layout(400, 710)
            val close = picker.dismiss(restore = true)
            close.currentPlayTime = close.duration / 2
            assertTrue(content.alpha > dim && content.alpha < 1f)
            close.currentPlayTime = close.duration
            assertEquals(1f, content.alpha, 0.01f)
            assertEquals(0f, content.translationY, 0.01f)
            assertEquals(0f, picker.alpha, 0.01f)

            stage.removeView(picker)
            val confirmed = SnoozeLayer(View(context), 1, false) {}
            stage.addView(confirmed)
            layout(400, 710)
            val fade = confirmed.dismiss(restore = false)
            fade.currentPlayTime = fade.duration / 2
            assertTrue(confirmed.alpha in 0.01f..0.99f)
            assertEquals(dim, content.alpha, 0.01f)
            fade.currentPlayTime = fade.duration
            assertEquals(dim, content.alpha, 0.01f)
            assertEquals(0f, confirmed.alpha, 0.01f)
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
