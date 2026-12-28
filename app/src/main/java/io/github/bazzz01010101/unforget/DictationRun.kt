package io.github.bazzz01010101.unforget

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Progress is derived from completed attempts. A cancelled recording never advances it. */
internal class DictationRun(private val file: File, private val total: Int, private val setId: String = "ru-1") {
    private fun read() = if (file.exists()) JSONObject(file.readText()) else
        JSONObject().put("set", setId).put("total", total).put("attempts", JSONArray())

    fun snapshot() = read().also { state ->
        val attempts = state.getJSONArray("attempts")
        state.put("completed", if (attempts.length() == 0) 0 else
            attempts.getJSONObject(attempts.length() - 1).getInt("number"))
    }

    fun save(number: Int, attempt: JSONObject) {
        val state = snapshot()
        val completed = state.getInt("completed")
        require(number in 1..total && number in completed..completed + 1)
        state.getJSONArray("attempts").put(attempt.put("number", number))
        state.put("completed", number)
        val temp = File.createTempFile("session", ".tmp", file.parentFile)
        try {
            FileOutputStream(temp).use {
                it.write(state.toString().toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    fun reset() = Files.deleteIfExists(file.toPath())
}
