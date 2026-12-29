package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDateTime
import java.time.LocalTime
import org.json.JSONArray

internal class ReminderStore(private val context: Context) {
    private val data = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        data.registerOnSharedPreferenceChangeListener(listener)

    fun stopObserving(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        data.unregisterOnSharedPreferenceChangeListener(listener)

    private val boot by lazy {
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
    }
    private fun origin() = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()

    private fun rawRecords() = EventBackup.readRecords(JSONArray(data.getString(RECORDS, "[]")))

    // One time base for the entire snapshot, committed atomically with the deadlines.
    private fun records(rows: List<Reminder> = rawRecords()): List<Reminder> {
        if (rows.none { it.timer && it.list == EventList.ACTIVE } || boot < 0 || data.getInt("boot", -1) != boot) return rows
        val now = origin()
        val delta = now - data.getLong("origin", now)
        return if (kotlin.math.abs(delta) < 1000) rows else rows.map { it.adjustTimer(delta) }
    }
    fun all(list: EventList = EventList.ACTIVE) = records().filter { it.list == list && !expired(it) }
    fun find(id: Int, list: EventList = EventList.ACTIVE) = all(list).find { it.id == id }

    fun retention(list: EventList) = data.getInt(list.name, 30)
    fun setRetention(list: EventList, days: Int) {
        require(list != EventList.ACTIVE && days in RETENTION_DAYS)
        purgeAndNextExpiry()
        check(data.edit().putInt(list.name, days).commit())
        DriveBackup(context).changed()
    }

    private fun expired(r: Reminder) = r.expiresAt(retention(r.list))?.let { it <= System.currentTimeMillis() } == true

    fun purgeAndNextExpiry(): Long? {
        val records = records()
        val kept = records.filterNot(::expired)
        if (kept.size != records.size) persist(kept, delivery = true)
        return kept.mapNotNull { it.expiresAt(retention(it.list)) }.minOrNull()
    }

    fun insert(title: String, eventAt: Long, alertAt: Long, advance: Long = 0, timer: Boolean = false, generatedTimerMinutes: Int? = null,
               recurrence: Recurrence = Recurrence.ONCE, seriesAnchor: LocalDateTime? = null,
               localTime: Boolean = !timer && !recurrence.once, alerts: List<AlertRule> = emptyList()): Reminder {
        val id = Math.incrementExact(data.getInt("lastId", 0))
        val r = Reminder(id, title, eventAt, alertAt, advance, timer, recurrence = recurrence, seriesAnchor = seriesAnchor,
            localTime = localTime, scheduledZone = java.time.ZoneId.systemDefault(), generatedTimerMinutes = generatedTimerMinutes,
            alerts = alerts, createdAt = System.currentTimeMillis())
        persist(records() + r, data.edit().putInt("lastId", id))
        return r
    }

    fun markDue(now: Long, repeatMinutes: Int, receivedAt: Long): List<Reminder> {
        val due = mutableListOf<Reminder>()
        val after = records().map { r ->
            r.fireIfDue(now, repeatMinutes)?.also { fired ->
                due.add(fired)
                val retry = r.fired && fired.alertIndex == r.alertIndex
                val nextRetry = fired.nextAlertAt != fired.deadlines().getOrNull(fired.alertIndex + 1)
                DeliveryLog.record(context, "DUE scheduledMs=${r.nextAlertAt} lateMs=${receivedAt - r.nextAlertAt} " +
                    "retry=$retry slot=${fired.alertIndex} nextMs=${fired.nextAlertAt} nextRetry=$nextRetry", r.id, fired.revision)
            } ?: r
        }
        if (due.isNotEmpty()) persist(after, delivery = true)
        return due
    }

    fun syncClocks(restored: Boolean = false) {
        val zone = java.time.ZoneId.systemDefault()
        val before = rawRecords()
        val timed = if (restored) before else records(before)
        val after = timed.map { if (it.list == EventList.ACTIVE) it.inZone(zone) else it }
        val newBoot = after.any { it.timer } && (restored || data.getInt("boot", -1) != boot)
        if (before != after || newBoot) persist(after, delivery = true)
    }

    fun update(r: Reminder, from: EventList = EventList.ACTIVE, continuation: Reminder? = null): Boolean {
        val records = records()
        if (records.none { it.id == r.id && it.list == from && !expired(it) && it.revision + 1 == r.revision }) return false
        if (continuation == null) {
            persist(records.map { if (it.id == r.id) r else it })
        } else {
            val id = Math.incrementExact(data.getInt("lastId", 0))
            val single = r.copy(id = id, revision = 1, recurrence = Recurrence.ONCE, seriesAnchor = null)
            persist(records.map { if (it.id == r.id) continuation else it } + single, data.edit().putInt("lastId", id))
        }
        return true
    }

    fun rename(id: Int, title: String) = persist(records().map {
        if (it.id == id && it.list == EventList.ACTIVE) {
            it.copy(title = title, generatedTimerMinutes = null, editedAt = System.currentTimeMillis())
        } else it
    })

    fun snapshot() = EventBackup(records().filterNot(::expired), retention(EventList.COMPLETED), retention(EventList.TRASH))

    fun replace(backup: EventBackup) {
        var lastId = data.getInt("lastId", 0)
        val restored = backup.events.map {
            lastId = Math.incrementExact(lastId)
            it.copy(id = lastId, revision = 1)
        }
        persist(restored, data.edit().putInt("lastId", lastId)
            .putInt(EventList.COMPLETED.name, backup.completedDays).putInt(EventList.TRASH.name, backup.trashDays))
    }

    private fun persist(records: List<Reminder>, editor: SharedPreferences.Editor = data.edit(), delivery: Boolean = false) {
        if (records.any { it.timer }) editor.putInt("boot", boot).putLong("origin", origin())
        val saved = editor.putString(RECORDS, EventBackup.writeRecords(records).toString()).commit()
        if (!saved && delivery) {
            // SharedPreferences already applied the new state in memory. Keep the
            // signal and its retry alive. A cold start will recheck the disk copy.
            DeliveryLog.record(context, "STATE_WRITE_FAILED")
            android.util.Log.e("Unforget", "Reminder state is only in memory. Retrying on next delivery.")
        } else check(saved)
        context.refreshWidgets(agendaOnly = true, records = records)
        if (saved) DriveBackup(context).changed()
    }

    companion object {
        const val RECORDS = "records"
        val RETENTION_DAYS = listOf(7, 30, 90, 365, 0)
    }
}

internal class Preferences(context: Context) {
    private val data = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)

    var darkTheme: Boolean
        get() = data.getBoolean("darkTheme", false)
        set(value) { data.edit().putBoolean("darkTheme", value).apply() }

    var darkIcons: Boolean
        get() = data.getBoolean("darkIcons", false)
        set(value) { data.edit().putBoolean("darkIcons", value).apply() }

    var sound: Boolean
        get() = data.getBoolean("sound", true)
        set(value) { data.edit().putBoolean("sound", value).apply() }
    var vibration: Boolean
        get() = data.getBoolean("vibration", true)
        set(value) { data.edit().putBoolean("vibration", value).apply() }
    var ringtone: String?
        get() = data.getString("ringtone", null)
        set(value) { data.edit().putString("ringtone", value).apply() }
    var repeatMinutes: Int
        get() = data.getInt("repeat", 5)
        set(value) { data.edit().putInt("repeat", value).apply() }
    var firstSnooze: Int
        get() = data.getInt("snooze1", 10)
        set(value) { data.edit().putInt("snooze1", value).apply() }
    var secondSnooze: Int
        get() = data.getInt("snooze2", 20)
        set(value) { data.edit().putInt("snooze2", value).apply() }
    var offlineVoice: Boolean
        get() = data.getBoolean("offlineVoice", true)
        set(value) { data.edit().putBoolean("offlineVoice", value).apply() }

    var voicePause: Int
        get() = data.getInt("voicePause", 2500)
        set(value) { data.edit().putInt("voicePause", value).apply() }

    val voiceCue get() = data.getInt("voiceCue", 1).coerceIn(0, VoiceCue.COUNT)
    val cueVolume get() = data.getInt("cueVolume", 35).coerceIn(0, 100)

    fun setVoiceCue(cue: Int, volume: Int) {
        data.edit().putInt("voiceCue", cue).putInt("cueVolume", volume).apply()
    }

    var defaultTime: LocalTime?
        get() = data.getString("defaultTime", null)?.let(LocalTime::parse)
        set(value) { data.edit().putString("defaultTime", value?.toString()).apply() }
    /** The hours repeats within a day run in unless told otherwise. */
    var waking: DayWindow
        get() = runCatching { DayWindow(data.getInt("wakeStart", DayWindow.WAKING.start), data.getInt("wakeEnd", DayWindow.WAKING.end)) }
            .getOrDefault(DayWindow.WAKING)
        set(value) { data.edit().putInt("wakeStart", value.start).putInt("wakeEnd", value.end).apply() }

    fun preset(index: Int) = data.getInt("preset$index", TimerScale.defaults[index])
    fun savePreset(index: Int, minutes: Int) {
        data.edit().putInt("preset$index", minutes).apply()
    }
}
