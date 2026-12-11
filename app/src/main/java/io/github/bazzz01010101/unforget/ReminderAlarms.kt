package io.github.bazzz01010101.unforget

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import java.time.Instant

internal const val EXTRA_ID = "reminderId"
internal const val EXTRA_REVISION = "revision"

internal class ReminderAlarms(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val store = ReminderStore(context)
    private val preferences = Preferences(context)

    fun hasExactAccess(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun schedule(reminder: Reminder) {
        val operation = broadcast(reminder, ACTION_FIRE)
        val time = maxOf(System.currentTimeMillis() + 500, reminder.nextAlertAt)
        if (hasExactAccess()) {
            try {
                val details = AlertActivity.intent(context, reminder.id, fromList = true)
                    .setAction("scheduled:${reminder.id}")
                val show = PendingIntent.getActivity(context, reminder.id, details, FLAGS)
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(time, show), operation)
                return
            } catch (_: SecurityException) {
                // Android can revoke exact-alarm access between the check and scheduling.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation)
    }

    fun update(reminder: Reminder): Boolean {
        if (!store.update(reminder)) return false
        schedule(reminder)
        notifications.cancel(reminder.id)
        return true
    }

    fun finish(reminder: Reminder) {
        val next = reminder.nextInSeries(Instant.now(), java.time.ZoneId.systemDefault())
        if (next != null) {
            update(next)
            return
        }
        archive(reminder, EventList.COMPLETED)
    }

    fun archive(reminder: Reminder, destination: EventList) {
        if (!store.update(reminder.archived(destination, System.currentTimeMillis()))) return
        cancel(reminder)
        refreshArchiveExpiry()
    }

    fun reactivate(original: Reminder, edited: Reminder = original): Boolean {
        if (original.list == EventList.ACTIVE || !edited.canReactivate(System.currentTimeMillis())) return false
        val active = edited.copy(list = EventList.ACTIVE, archivedAt = 0, fired = false, triggeredAt = 0, revision = original.revision + 1)
        if (!store.update(active, original.list)) return false
        schedule(active)
        refreshArchiveExpiry()
        return true
    }

    fun restoreBackup(backup: EventBackup) {
        val old = store.all()
        store.replace(backup)
        old.forEach(::cancel)
        restore()
    }

    fun refreshArchiveExpiry() {
        val expiry = store.purgeAndNextExpiry()
        val operation = PendingIntent.getBroadcast(context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_PURGE), FLAGS)
        if (expiry == null) alarms.cancel(operation)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, expiry, operation)
    }

    private fun cancel(reminder: Reminder) {
        alarms.cancel(broadcast(reminder, ACTION_FIRE))
        notifications.cancel(reminder.id)
    }

    fun fire(id: Int, revision: Long) {
        val active = store.find(id) ?: return
        if (active.revision != revision || active.nextAlertAt > System.currentTimeMillis() + 500) return
        val next = active.copy(
            fired = true,
            triggeredAt = active.triggeredAt.takeIf { active.fired && it > 0 } ?: active.nextAlertAt,
            nextAlertAt = Instant.now().plusSeconds(preferences.repeatMinutes * 60L).toEpochMilli(),
            revision = revision + 1
        )
        if (!store.update(next)) return
        schedule(next)
        notify(next)
    }

    fun restore() {
        store.all().forEach(::schedule)
        refreshArchiveExpiry()
    }

    private fun soundUri() = preferences.ringtone?.let(Uri::parse)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    fun channelId() = "alerts-${preferences.sound}-${preferences.vibration}-${soundUri().hashCode()}"

    private fun notify(reminder: Reminder) {
        if (!notifications.areNotificationsEnabled()) return
        val uri = soundUri()
        val channelId = channelId()
        val channel = NotificationChannel(channelId, "Напоминания", NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(preferences.vibration)
        channel.setSound(
            if (preferences.sound) uri else null,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        )
        notifications.createNotificationChannel(channel)

        val details = Intent(context, AlertActivity::class.java)
            .setAction("alert:${reminder.id}")
            .putExtra(EXTRA_ID, reminder.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val page = PendingIntent.getActivity(context, reminder.id, details, FLAGS)
        val controls = RemoteViews(context.packageName, R.layout.notification_reminder).apply {
            setTextViewText(R.id.notice_title, reminder.title)
            setTextViewText(R.id.notice_time, Formats.dateTime(reminder.eventAt))
            setTextViewText(R.id.notice_first, "+${Formats.duration(preferences.firstSnooze.toLong())}")
            setTextViewText(R.id.notice_second, "+${Formats.duration(preferences.secondSnooze.toLong())}")
            setOnClickPendingIntent(R.id.notice_finish, broadcast(reminder, ACTION_FINISH))
            setOnClickPendingIntent(R.id.notice_first, broadcast(reminder, ACTION_FIRST, preferences.firstSnooze))
            setOnClickPendingIntent(R.id.notice_second, broadcast(reminder, ACTION_SECOND, preferences.secondSnooze))
        }
        val notice = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT)
            .setContentTitle(reminder.title)
            .setContentText(Formats.dateTime(reminder.eventAt))
            .setContentIntent(page)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(false)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomHeadsUpContentView(controls)
            .setCustomBigContentView(controls)
        if (Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()) {
            notice.setFullScreenIntent(page, true)
        }
        notifications.notify(reminder.id, notice.build())
    }

    private fun broadcast(reminder: Reminder, action: String, minutes: Int = 0) = PendingIntent.getBroadcast(
        context,
        reminder.id,
        Intent(context, ReminderReceiver::class.java).setAction(action)
            .putExtra(EXTRA_ID, reminder.id)
            .putExtra(EXTRA_REVISION, reminder.revision)
            .putExtra("minutes", minutes),
        FLAGS
    )

    companion object {
        const val ACTION_PURGE = "io.github.bazzz01010101.unforget.PURGE"
        const val ACTION_FIRE = "io.github.bazzz01010101.unforget.FIRE"
        const val ACTION_FINISH = "io.github.bazzz01010101.unforget.FINISH"
        const val ACTION_FIRST = "io.github.bazzz01010101.unforget.SNOOZE_FIRST"
        const val ACTION_SECOND = "io.github.bazzz01010101.unforget.SNOOZE_SECOND"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = ReminderAlarms(context)
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val revision = intent.getLongExtra(EXTRA_REVISION, 0)
        when (intent.action) {
            ReminderAlarms.ACTION_PURGE -> alarms.refreshArchiveExpiry()
            ReminderAlarms.ACTION_FIRE -> alarms.fire(id, revision)
            ReminderAlarms.ACTION_FINISH, ReminderAlarms.ACTION_FIRST, ReminderAlarms.ACTION_SECOND -> {
                val reminder = ReminderStore(context).find(id) ?: return
                if (reminder.revision != revision || !reminder.fired) return
                if (intent.action == ReminderAlarms.ACTION_FINISH) {
                    alarms.finish(reminder)
                } else {
                    val minutes = intent.getIntExtra("minutes", 0)
                    if (minutes > 0) alarms.update(reminder.snooze(Instant.now(), minutes.toLong()))
                }
            }
        }
    }
}

class ScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                ReminderAlarms(context).restore()
            }
        }
    }
}
