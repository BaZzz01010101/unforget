package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime

internal class ReminderStore(context: Context) {
    private val data = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        data.registerOnSharedPreferenceChangeListener(listener)
    }

    fun stopObserving(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        data.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun all(): List<Reminder> {
        val records = JSONArray(data.getString(RECORDS, "[]"))
        return List(records.length()) { index ->
            val record = records.getJSONObject(index)
            Reminder(
                record.getInt("id"),
                record.getString("title"),
                record.getLong("eventAt"),
                record.getLong("nextAlertAt"),
                record.optLong("advanceMinutes"),
                record.optBoolean("timer"),
                record.optBoolean("fired"),
                record.optLong("revision", 1),
                Recurrence.decode(record.optString("recurrence")),
                record.optString("seriesAnchor").takeIf { it.isNotEmpty() }?.let(LocalDateTime::parse)
            )
        }
    }

    fun find(id: Int) = all().firstOrNull { it.id == id }

    fun insert(title: String, eventAt: Long, alertAt: Long, advance: Long = 0, timer: Boolean = false,
               recurrence: Recurrence = Recurrence.ONCE, seriesAnchor: LocalDateTime? = null): Reminder {
        val id = data.getInt("lastId", 0) + 1
        val reminder = Reminder(id, title, eventAt, alertAt, advance, timer, recurrence = recurrence, seriesAnchor = seriesAnchor)
        persist(all() + reminder, id)
        return reminder
    }

    fun update(reminder: Reminder): Boolean {
        val records = all()
        if (records.none { it.id == reminder.id && it.revision + 1 == reminder.revision }) return false
        persist(records.map { if (it.id == reminder.id) reminder else it })
        return true
    }

    fun rename(id: Int, title: String) {
        persist(all().map { if (it.id == id) it.copy(title = title) else it })
    }

    fun remove(id: Int) = persist(all().filterNot { it.id == id })

    private fun persist(records: List<Reminder>, lastId: Int? = null) {
        val json = JSONArray()
        records.forEach { reminder ->
            json.put(JSONObject()
                .put("id", reminder.id)
                .put("title", reminder.title)
                .put("eventAt", reminder.eventAt)
                .put("nextAlertAt", reminder.nextAlertAt)
                .put("advanceMinutes", reminder.advanceMinutes)
                .put("timer", reminder.timer)
                .put("fired", reminder.fired)
                .put("recurrence", reminder.recurrence.name)
                .put("seriesAnchor", reminder.seriesAnchor?.toString())
                .put("revision", reminder.revision))
        }
        val editor = data.edit().putString(RECORDS, json.toString())
        if (lastId != null) editor.putInt("lastId", lastId)
        check(editor.commit()) { "Could not persist reminders" }
    }

    companion object { const val RECORDS = "records" }
}

internal class Preferences(context: Context) {
    private val data = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)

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
    var defaultTime: LocalTime?
        get() = data.getString("defaultTime", null)?.let(LocalTime::parse)
        set(value) { data.edit().putString("defaultTime", value?.toString()).apply() }

    fun preset(index: Int) = data.getInt("preset$index", TimerScale.defaults[index])
    fun savePreset(index: Int, minutes: Int) {
        data.edit().putInt("preset$index", minutes).apply()
    }
}
