package io.github.bazzz01010101.unforget

import java.time.LocalDateTime
import org.json.JSONArray
import org.json.JSONObject

internal data class EventBackup(val events: List<Reminder>, val completedDays: Int, val trashDays: Int) {
    fun encode(): String = JSONObject().put("format", "unforget-events").put("version", 1)
        .put("completedDays", completedDays).put("trashDays", trashDays).put("events", writeRecords(events)).toString()

    companion object {
        fun decode(text: String): EventBackup {
            val root = JSONObject(text)
            require(root.get("format") == "unforget-events" && root.get("version") == 1)
            val completed = root.get("completedDays")
            val trash = root.get("trashDays")
            require(completed is Int && completed in ReminderStore.RETENTION_DAYS)
            require(trash is Int && trash in ReminderStore.RETENTION_DAYS)
            val array = root.getJSONArray("events")
            val timestamps = -62135596800000L..253402300799999L // Years 1 through 9999.
            for (i in 0 until array.length()) {
                val row = array.getJSONObject(i)
                for (field in listOf("id", "eventAt", "nextAlertAt", "advanceMinutes", "revision", "archivedAt", "triggeredAt")) {
                    val value = row.get(field)
                    require(value is Int || value is Long)
                }
                require(row.get("title") is String && row.get("timer") is Boolean && row.get("fired") is Boolean)
                require(row.get("list") is String && row.get("recurrence") is String)
                for (field in listOf("createdAt", "editedAt")) {
                    val value = row.opt(field) ?: continue
                    require((value is Int || value is Long) && row.getLong(field) in 0..timestamps.last)
                }
                // Legacy records omit these fields. A malformed schedule must not silently
                // turn into a single alert or reset a reminder's progress on restore.
                if (row.has("alerts")) {
                    val alerts = row.getJSONArray("alerts")
                    for (n in 0 until alerts.length()) require(alerts.get(n) is String)
                }
                if (row.has("alertIndex")) require(row.get("alertIndex") is Int)
                if (row.has("attempts")) require(row.get("attempts") is Int)
                if (row.has("localTime")) require(row.get("localTime") is Boolean)
                EventList.valueOf(row.getString("list"))
                requireNotNull(Recurrence.parse(row.getString("recurrence")))
                require(row.getLong("id") in 1..Int.MAX_VALUE.toLong())
                require(row.getLong("eventAt") in timestamps && row.getLong("nextAlertAt") in timestamps)
                require(row.getLong("advanceMinutes") in 0..(timestamps.last - timestamps.first) / 60000)
                require(row.getLong("triggeredAt") in 0..timestamps.last)
            }
            val events = readRecords(array)
            require(events.distinctBy { it.id }.size == events.size)
            require(events.all { it.title.isNotBlank() && (if (it.list == EventList.ACTIVE) it.archivedAt == 0L
                else it.archivedAt in 1..timestamps.last) })
            return EventBackup(events, completed, trash)
        }

        /** Events saved before titles were capitalized get their capital letter here. */
        fun readRecords(array: JSONArray) = List(array.length()) { index ->
            val r = array.getJSONObject(index)
            val rule = Recurrence.decode(r.optString("recurrence"))
            val timer = r.optBoolean("timer")
            val rules = r.optJSONArray("alerts")
            val alerts = if (rules == null) emptyList() else List(rules.length()) { AlertRule.decode(rules.getString(it)) }
            Reminder(r.getInt("id"), Formats.title(r.getString("title")), r.getLong("eventAt"), r.getLong("nextAlertAt"),
                r.optLong("advanceMinutes"), timer, r.optBoolean("fired"), r.optLong("revision", 1), rule,
                r.optString("seriesAnchor").takeIf(String::isNotEmpty)?.let(LocalDateTime::parse),
                EventList.valueOf(r.optString("list", "ACTIVE")), r.optLong("archivedAt"), r.optLong("triggeredAt"),
                !timer && r.optBoolean("localTime", !rule.once),
                r.optString("scheduledZone").takeIf(String::isNotEmpty)?.let(java.time.ZoneId::of),
                r.optInt("generatedTimerMinutes").takeIf { timer && it in 1..720 }, alerts,
                r.optInt("alertIndex"), r.optInt("attempts"), r.optLong("createdAt"), r.optLong("editedAt")).also {
                require(it.alertIndex in 0..maxOf(0, alerts.lastIndex) && it.attempts in 0..3)
            }
        }

        fun writeRecords(events: List<Reminder>) = JSONArray().apply {
            for (r in events) put(JSONObject().put("id", r.id).put("title", r.title).put("eventAt", r.eventAt)
                .put("nextAlertAt", r.nextAlertAt).put("advanceMinutes", r.advanceMinutes).put("timer", r.timer)
                .put("createdAt", r.createdAt.takeIf { it > 0 }).put("editedAt", r.editedAt.takeIf { it > 0 })
                .put("generatedTimerMinutes", r.generatedTimerMinutes)
                .put("alerts", JSONArray(r.alerts.map { it.encode() }))
                .put("alertIndex", r.alertIndex).put("attempts", r.attempts)
                .put("fired", r.fired).put("revision", r.revision).put("recurrence", r.recurrence.encode())
                .put("seriesAnchor", r.seriesAnchor?.toString()).put("list", r.list.name).put("archivedAt", r.archivedAt)
                .put("triggeredAt", r.triggeredAt).put("localTime", r.localTime).put("scheduledZone", r.scheduledZone?.id))
        }
    }
}
