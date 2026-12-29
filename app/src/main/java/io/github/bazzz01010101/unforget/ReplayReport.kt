package io.github.bazzz01010101.unforget

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime

/** Evaluate saved audio at the original wall time, without changing progress or scheduling anything. */
internal class ReplayReport(private val prompts: List<DictationPrompt>) {
    private val results = JSONArray()
    private val latest = mutableMapOf<Int, JSONObject>()
    val count get() = latest.size
    val exact get() = latest.values.count { it.getJSONArray("differences").length() == 0 }
    val correct get() = latest.values.count {
        val diff = it.getJSONArray("differences")
        (0 until diff.length()).all { index -> diff.getString(index) == "title" }
    }

    fun add(row: JSONObject, first: String, review: TinyEngine.Review) {
        val number = row.getInt("number")
        val prompt = prompts[number - 1]
        require(prompt.phrase == row.getString("prompt"))
        val result = prompt.evaluate(review.text, ZonedDateTime.parse(row.getString("at")),
            if (row.isNull("defaultTime")) null else LocalTime.parse(row.getString("defaultTime")),
            DayWindow(row.getInt("wakeStart"), row.getInt("wakeEnd")), row.getInt("pauseMs"))
            .put("number", number).put("firstPass", first).put("reviewMs", review.elapsedMs)
            .put("passes", review.passes).put("previous", row.getString("transcript"))
        latest[number] = result
        results.put(result)
    }

    fun json() = JSONObject().put("set", "ru-2-replay").put("attempts", results)
        .put("completed", count).put("correctSchedules", correct).put("exact", exact)
}
