package io.github.bazzz01010101.unforget

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.widget.RemoteViews
import java.time.Instant

internal const val EXTRA_ID = "reminderId"
internal const val EXTRA_REVISION = "revision"

internal class ReminderAlarms(base: Context) {
    private val context = base.localized()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val store = ReminderStore(context)
    private val preferences = Preferences(context)

    fun hasExactAccess(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun wakeup(action: String) = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setAction(action), FLAGS)

    /** One system alarm wakes the queue. A stale delivery can only process currently due records. */
    fun scheduleNext() {
        val reminder = store.all().minByOrNull { it.nextAlertAt }
        val operation = wakeup(ACTION_FIRE)
        val recovery = wakeup(ACTION_RECOVER)
        if (reminder == null) {
            alarms.cancel(operation)
            alarms.cancel(recovery)
            return
        }
        val time = maxOf(System.currentTimeMillis() + 500, reminder.nextAlertAt)
        try {
            if (hasExactAccess()) {
                try {
                    val details = AlertActivity.intent(context, reminder.id, fromList = true)
                        .setAction("scheduled:${reminder.id}")
                    val show = PendingIntent.getActivity(context, reminder.id, details, FLAGS)
                    alarms.setAlarmClock(AlarmManager.AlarmClockInfo(time, show), operation)
                    DeliveryLog.record(context, "SCHEDULED exact=true at=${Instant.ofEpochMilli(time)}", reminder.id, reminder.revision)
                    // Android cancels exact alarms and kills the app on revocation. This
                    // independent inexact wakeup survives and is replaced on normal delivery.
                    if (Build.VERSION.SDK_INT >= 31) {
                        context.tryAlert("RECOVERY_FAILED", reminder.id, reminder.revision) {
                            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time + 30_000, recovery)
                            DeliveryLog.record(context, "RECOVERY_SCHEDULED exact=false atMs=${time + 30_000}", reminder.id, reminder.revision)
                        }
                    }
                    return
                } catch (_: SecurityException) {
                    DeliveryLog.record(context, "EXACT_ACCESS_CHANGED", reminder.id)
                }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation)
            DeliveryLog.record(context, "SCHEDULED exact=false at=${Instant.ofEpochMilli(time)}", reminder.id, reminder.revision)
            alarms.cancel(recovery)
        } catch (e: RuntimeException) {
            DeliveryLog.record(context, "SCHEDULE_FAILED", reminder.id, reminder.revision, e)
            android.util.Log.e("Unforget", "Cannot register next reminder", e)
            context.message(context.getString(R.string.schedule_failed))
        }
    }

    private fun removeLegacyAlarms() {
        val migration = context.getSharedPreferences("alarm_state", Context.MODE_PRIVATE)
        if (migration.getBoolean("queue", false)) return
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE)
        for (r in store.all()) {
            PendingIntent.getBroadcast(context, r.id, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let { alarms.cancel(it) }
        }
        migration.edit().putBoolean("queue", true).apply()
    }

    fun snooze(reminder: Reminder, minutes: Int): Boolean {
        val now = Instant.now()
        if (!reminder.fired || minutes !in 1..reminder.snoozeOptions(now, java.time.ZoneId.systemDefault()).maxMinutes)
            return false
        return update(reminder.snooze(now, minutes.toLong()))
    }

    fun postpone(moved: Reminder): Boolean {
        val original = store.find(moved.id) ?: return false
        return update(moved, original.continuationAfterMove(moved, Instant.now(), java.time.ZoneId.systemDefault()))
    }

    fun update(reminder: Reminder, continuation: Reminder? = null): Boolean {
        if (!store.update(reminder, continuation = continuation)) return false
        scheduleNext()
        cancel(reminder)
        return true
    }

    fun answer(reminder: Reminder) {
        val next = reminder.acknowledge()
        if (next != null) update(next) else finish(reminder)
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
        scheduleNext()
        refreshArchiveExpiry()
    }

    fun reactivate(original: Reminder, edited: Reminder = original): Boolean {
        val restored = edited.inZone(java.time.ZoneId.systemDefault())
        if (original.list == EventList.ACTIVE || !restored.canReactivate(System.currentTimeMillis())) return false
        val active = restored.copy(list = EventList.ACTIVE, archivedAt = 0, fired = false, triggeredAt = 0, revision = original.revision + 1)
        if (!store.update(active, original.list)) return false
        scheduleNext()
        refreshArchiveExpiry()
        return true
    }

    fun restoreBackup(backup: EventBackup) {
        val old = store.all()
        store.replace(backup)
        old.forEach { cancel(it, updateGroup = false) }
        notifications.cancel(SUMMARY_ID)
        restore()
    }

    fun refreshArchiveExpiry() {
        val expiry = store.purgeAndNextExpiry()
        val operation = PendingIntent.getBroadcast(context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_PURGE), FLAGS)
        context.tryAlert("PURGE_SCHEDULE_FAILED", 0) {
            if (expiry == null) alarms.cancel(operation)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, expiry, operation)
        }
    }

    private fun cancel(reminder: Reminder, updateGroup: Boolean = true) {
        Ringer.stop(reminder.id)
        notifications.cancel(reminder.id)
        if (updateGroup) regroup(reminder.id)
    }

    fun fire(receivedAt: Long, recovery: Boolean) {
        DeliveryLog.wake(context, recovery, receivedAt)
        val now = System.currentTimeMillis()
        val due = store.markDue(now, preferences.repeatMinutes, receivedAt)
        if (due.isEmpty()) DeliveryLog.record(context, "NOTHING_DUE")
        context.tryAlert("RESCHEDULE_FAILED", 0) { scheduleNext() }
        val lead = due.firstOrNull() ?: return
        val group = context.tryAlert("GROUP_FAILED", lead.id) {
            val visible = notifications.activeNotifications.filter { it.notification.channelId == CHANNEL_ID }
            val posted = visible.associateBy { it.id }
            val members = (due + store.all().filter { it.fired && it.id in posted }).distinctBy { it.id }
            if (members.size > 1) {
                for (member in members.drop(due.size)) {
                    if (posted[member.id]?.notification?.group != GROUP) postQuietly(member, grouped = true)
                }
                val visibleScreen = RingingActivity.showing && context.getSystemService(PowerManager::class.java).isInteractive
                notifications.notify(SUMMARY_ID, summary(members, alert = !visibleScreen))
                true
            } else false
        } ?: false
        // A batch has one audible/full-screen alert. Every other child still has its own actions.
        for (member in due.drop(1)) postQuietly(member, group)
        context.tryAlert("SIGNAL_FAILED", lead.id, lead.revision) {
            signal(lead, group)
        }
    }

    /**
     * Shows a fired reminder and rings for it. The app plays the sound and vibration itself, from a foreground
     * service while exact alarms are allowed, so they don't depend on the notification channel's settings.
     */
    private fun signal(reminder: Reminder, grouped: Boolean) {
        // Start a fresh notification for each real alarm. Foreground service updates to the
        // same notification must not generate a second heads-up when the sound stops.
        if (!grouped) context.tryAlert("CANCEL_FAILED", reminder.id, reminder.revision) { notifications.cancel(reminder.id) }
        val rings = preferences.sound || preferences.vibration
        // Without exact-alarm access the alarm can't start a foreground service, and Android 14 refuses the type.
        val exact = context.tryAlert("ACCESS_CHECK_FAILED", reminder.id, reminder.revision) { hasExactAccess() } == true
        val status = runCatching {
            "enabled=${notifications.areNotificationsEnabled()} importance=${notifications.getNotificationChannel(CHANNEL_ID)?.importance}"
        }.getOrDefault("status=unknown")
        DeliveryLog.record(context, "SIGNAL exact=$exact sound=${preferences.sound} vibration=${preferences.vibration} $status",
            reminder.id, reminder.revision)
        val service = rings && exact && context.requestAlertService(reminder, grouped)
        if (!service) deliverDirect(reminder, rings, grouped)
        // A blocked notification can't show the alert, but an open app may show it directly.
        if (!canShowNotifications() && appInForeground()) {
            context.startActivity(AlertActivity.intent(context, reminder.id))
        }
    }

    fun deliverDirect(reminder: Reminder, rings: Boolean, grouped: Boolean = false) {
        context.tryAlert("NOTIFY_FAILED", reminder.id, reminder.revision) {
            val notification = notice(reminder, grouped = grouped)
            notifications.notify(reminder.id, notification)
            DeliveryLog.record(context, "NOTIFY_RETURNED fullScreen=${notification.fullScreenIntent != null}", reminder.id, reminder.revision)
        }
        if (rings) Ringer.start(context.applicationContext, reminder.id)
    }

    fun restore(restored: Boolean = false) {
        context.tryAlert("CHANNEL_FAILED", 0) { ensureChannel() }
        context.tryAlert("OLD_ALARM_CLEANUP_FAILED", 0) { removeLegacyAlarms() }
        store.syncClocks(restored)
        scheduleNext()
        context.refreshWidgets(eventsOnly = true)
        DriveBackup(context).schedule()
        refreshArchiveExpiry()
    }

    fun channel(): NotificationChannel? {
        ensureChannel()
        return notifications.getNotificationChannel(CHANNEL_ID)
    }

    fun canShowNotifications() = notifications.areNotificationsEnabled() &&
        channel()?.importance != NotificationManager.IMPORTANCE_NONE

    private fun appInForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    /**
     * One silent, high-importance channel shows the alert; [Ringer] makes the sound. Earlier versions made a
     * sounding channel per sound setting ("alerts-…"), and Android keeps a user's changes to a channel for
     * good: a channel muted in settings stays muted. Those channels are removed.
     */
    private fun ensureChannel() {
        val existing = notifications.getNotificationChannel(CHANNEL_ID)
        val name = context.getString(R.string.channel_name)
        val description = context.getString(R.string.channel_description)
        if (existing == null) {
            val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH)
            channel.description = description
            channel.setSound(null, null)
            channel.enableVibration(false)
            notifications.createNotificationChannel(channel)
        } else if (existing.name != name || existing.description != description) {
            existing.name = name
            existing.description = description
            notifications.createNotificationChannel(existing)
        }
        context.tryAlert("CHANNEL_CLEANUP_FAILED", 0) {
            notifications.notificationChannels.filter { it.id.startsWith("alerts-") }
                .forEach { notifications.deleteNotificationChannel(it.id) }
        }
    }

    private fun postQuietly(reminder: Reminder, grouped: Boolean) {
        context.tryAlert("NOTIFY_FAILED", reminder.id, reminder.revision) {
            notifications.notify(reminder.id, notice(reminder, refresh = true, grouped = grouped))
        }
    }

    internal fun summary(members: List<Reminder>, alert: Boolean = false): Notification {
        ensureChannel()
        val title = context.getString(R.string.alert_group, members.size)
        val lines = members.take(5).map { context.formats.title(it).take(100) }
        val style = Notification.InboxStyle().setBigContentTitle(title)
        lines.forEach { style.addLine(it) }
        val open = AlertActivity.intent(context, members.first().id).setAction("alert:group")
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(lines.joinToString(" · "))
            .setStyle(style)
            .setContentIntent(PendingIntent.getActivity(context, SUMMARY_ID, open, FLAGS))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(false)
            .setOnlyAlertOnce(!alert)
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(if (alert) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_CHILDREN)
        if (alert) fullScreen(builder, members.first())
        return builder.build()
    }

    private fun fullScreen(builder: Notification.Builder, reminder: Reminder) {
        if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) return
        val launch = AlertActivity.intent(context, reminder.id).setAction("ring:${reminder.id}")
        builder.setFullScreenIntent(PendingIntent.getActivity(context, reminder.id, launch, FLAGS), true)
    }

    // Work from visible notifications so that dismissing a child does not bring it back before its retry.
    fun regroup(exclude: Int) {
        context.tryAlert("GROUP_FAILED", exclude) {
            val active = notifications.activeNotifications
            if (active.none { it.id == SUMMARY_ID }) return@tryAlert
            val ids = active.filter { it.id != exclude && it.notification.group == GROUP }.map { it.id }.toSet()
            val left = store.all().filter { it.fired && it.id in ids }
            if (left.size > 1) {
                notifications.notify(SUMMARY_ID, summary(left))
            } else {
                // Detach the survivor first. Cancelling the summary removes all of its children.
                left.singleOrNull()?.let { postQuietly(it, grouped = false) }
                notifications.cancel(SUMMARY_ID)
            }
        }
    }

    fun refreshNotifications(onlyId: Int? = null) {
        if (!canShowNotifications()) return
        for (active in notifications.activeNotifications) {
            if (onlyId != null && active.id != onlyId) continue
            if (active.notification.channelId != CHANNEL_ID || active.id == Ringer.ringing ||
                active.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) continue
            val reminder = store.find(active.id)?.takeIf { it.fired } ?: continue
            postQuietly(reminder, active.notification.group == GROUP)
        }
        if (onlyId == null) regroup(0)
    }

    internal fun notice(reminder: Reminder, refresh: Boolean = false, grouped: Boolean = false): Notification {
        ensureChannel()
        val details = AlertActivity.intent(context, reminder.id).setAction("alert:${reminder.id}")
        val page = PendingIntent.getActivity(context, reminder.id, details, FLAGS)
        val formats = context.formats
        val event = Instant.ofEpochMilli(reminder.eventAt).atZone(java.time.ZoneId.systemDefault())
        val clock = formats.clock.format(event)
        val next = formats.nextPlanned(reminder)
        val heading = formats.alertHeading(reminder)
        val time = listOfNotNull("$clock · ${formats.date(event.toLocalDate())}", next).joinToString("\n")
        val title = listOfNotNull(heading, formats.title(reminder)).joinToString(" · ")
        val limit = reminder.snoozeOptions(Instant.now(), java.time.ZoneId.systemDefault()).maxMinutes
        fun controls(compact: Boolean) = RemoteViews(context.packageName, R.layout.notification_reminder).apply {
            setImageViewResource(R.id.notice_finish, if (next == null) R.drawable.ic_finish else R.drawable.ic_check)
            setContentDescription(R.id.notice_finish, context.getString(if (next == null) R.string.notification_finish else R.string.acknowledge))
            val compactTitle = if (heading == null) "$clock · $title" else "$heading · $clock · ${formats.title(reminder)}"
            setTextViewText(R.id.notice_title, if (compact) compactTitle else title)
            if (compact && next == null) setViewVisibility(R.id.notice_time, android.view.View.GONE)
            setTextViewText(R.id.notice_time, if (compact) next else time)
            fun delayButton(id: Int, action: String, minutes: Int) {
                val visible = minutes in 1..limit
                setViewVisibility(id, if (visible) android.view.View.VISIBLE else android.view.View.GONE)
                if (visible) {
                    val label = "+" + formats.duration(minutes.toLong())
                    setTextViewText(id, label.replace(" ", ""))
                    setContentDescription(id, label)
                    setOnClickPendingIntent(id, broadcast(reminder, action, minutes))
                }
            }
            setOnClickPendingIntent(R.id.notice_finish, broadcast(reminder, ACTION_FINISH))
            delayButton(R.id.notice_first, ACTION_FIRST, preferences.firstSnooze)
            delayButton(R.id.notice_second, ACTION_SECOND, preferences.secondSnooze)
        }
        val notice = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(time)
            .setContentIntent(page)
            .setDeleteIntent(broadcast(reminder, ACTION_SILENCE))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(false)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomHeadsUpContentView(controls(true))
            .setCustomBigContentView(controls(false))
            .setOnlyAlertOnce(true)
        if (grouped || refresh) {
            // Some launchers treat detaching the last child as a new heads-up alert.
            // A private key keeps that update silent and separate from any other reminder.
            notice.setGroup(if (grouped) GROUP else "quiet:${reminder.id}")
            notice.setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        } else fullScreen(notice, reminder)
        if (Build.VERSION.SDK_INT >= 31) {
            // As the ringing service's notification it would otherwise appear only after about 10 seconds.
            notice.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return notice.build()
    }

    private fun broadcast(reminder: Reminder, action: String, minutes: Int = 0) = PendingIntent.getBroadcast(
        context,
        reminder.id,
        Intent(context, ReminderReceiver::class.java).setAction(action)
            .setIdentifier("${reminder.id}:${reminder.revision}")
            .putExtra(EXTRA_ID, reminder.id)
            .putExtra(EXTRA_REVISION, reminder.revision)
            .putExtra("minutes", minutes),
        FLAGS
    )

    companion object {
        private const val GROUP = "unanswered"
        private const val SUMMARY_ID = -1
        const val CHANNEL_ID = "signals"
        const val ACTION_SILENCE = "io.github.bazzz01010101.unforget.SILENCE"
        const val ACTION_PURGE = "io.github.bazzz01010101.unforget.PURGE"
        const val ACTION_FIRE = "io.github.bazzz01010101.unforget.FIRE"
        const val ACTION_RECOVER = "io.github.bazzz01010101.unforget.RECOVER"
        const val ACTION_FINISH = "io.github.bazzz01010101.unforget.FINISH"
        const val ACTION_FIRST = "io.github.bazzz01010101.unforget.SNOOZE_FIRST"
        const val ACTION_SECOND = "io.github.bazzz01010101.unforget.SNOOZE_SECOND"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

// A rejected or unresolved start must leave the in-process signal path available.
internal fun Context.requestAlertService(reminder: Reminder, grouped: Boolean = false): Boolean {
    DeliveryLog.record(this, "SERVICE_REQUEST", reminder.id, reminder.revision)
    val id = reminder.id
    val revision = reminder.revision
    tryAlert("WAKE_ACQUIRE_FAILED", id, revision) { AlertHandoff.begin(this, id, revision) }
    val started = tryAlert("SERVICE_DENIED", id, revision) {
        startForegroundService(AlertService.intent(this, id).putExtra(EXTRA_REVISION, revision)
            .putExtra("grouped", grouped))
    }
    if (started == null) AlertHandoff.finish(this, id, revision)
    DeliveryLog.record(this, "SERVICE_RETURNED resolved=${started != null}", id, revision)
    return started != null
}

// An old notification or a queued start must never control a later attempt for the same event.
internal fun Reminder?.currentSignal(revision: Long) = this?.takeIf { it.fired && it.revision == revision }

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val receivedAt = System.currentTimeMillis()
        if (intent.action == ReminderAlarms.ACTION_FIRE || intent.action == ReminderAlarms.ACTION_RECOVER) {
            try {
                ReminderAlarms(context).fire(receivedAt, intent.action == ReminderAlarms.ACTION_RECOVER)
            } finally {
                goAsync()?.let(DeliveryLog::finishAfterWrites)
            }
            return
        }
        val alarms = ReminderAlarms(context)
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val revision = intent.getLongExtra(EXTRA_REVISION, 0)
        when (intent.action) {
            ReminderAlarms.ACTION_PURGE -> alarms.refreshArchiveExpiry()
            ReminderAlarms.ACTION_SILENCE, ReminderAlarms.ACTION_FINISH,
            ReminderAlarms.ACTION_FIRST, ReminderAlarms.ACTION_SECOND -> {
                val reminder = ReminderStore(context).find(id).currentSignal(revision) ?: return
                if (intent.action == ReminderAlarms.ACTION_SILENCE) {
                    DeliveryLog.record(context, "DISMISSED", id, revision)
                    Ringer.stop(id)
                    alarms.regroup(id)
                } else if (intent.action == ReminderAlarms.ACTION_FINISH) {
                    alarms.answer(reminder)
                } else {
                    val minutes = intent.getIntExtra("minutes", 0)
                    if (minutes > 0 && !alarms.snooze(reminder, minutes)) {
                        alarms.refreshNotifications(id)
                        context.localized().run { message(getString(R.string.snooze_expired)) }
                    }
                }
            }
        }
    }
}

class ScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCALE_CHANGED -> context.refreshLanguage()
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
