package io.github.bazzz01010101.unforget

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZonedDateTime
import org.json.JSONObject

/** Desktop runner for tools/speech. Keep the app's transcript, review and parser in the loop. */
internal object SpeechProbe {
    private fun samples(file: File): FloatArray {
        require(file.length() in 46..1_920_044)
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val bytes = data.limit() - 44
        // Only canonical PCM WAVs from the generator or the app.
        require(data.getInt(16) == 16 && data.getInt(20) == 65537 && data.getInt(24) == 16000)
        require(data.getShort(34).toInt() == 16 && data.getInt(40) == bytes && bytes % 2 == 0)
        data.position(44)
        return FloatArray(bytes / 2) { data.short / 32768f }
    }

    private fun decode(model: Long, pcm: FloatArray, language: String): String {
        val session = TinyNative.start(model, language)
        check(session != 0L)
        try {
            val text = Transcript()
            for (offset in pcm.indices step 1600) {
                val chunk = pcm.copyOfRange(offset, minOf(offset + 1600, pcm.size))
                text.accept(TinyNative.step(session, chunk).decodeToString())
            }
            text.accept(TinyNative.step(session, null).decodeToString())
            return text.finalText()
        } finally {
            TinyNative.close(session)
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        val out = System.out.bufferedWriter(Charsets.UTF_8)
        val folder = File(args[0])
        val model = if (args.size >= 2) {
            TinyNative.load(File(args[1], "en-ru-uk.tzf").path, File(args[1], "silero_vad.onnx").path)
                .also { check(it != 0L) }
        } else 0L
        try {
            System.`in`.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                val row = JSONObject(line)
                val language = row.getString("language")
                require(language == "en" || language == "ru")
                val key = row.getString("key").split('|')
                require(key.size in 6..7)
                val prompt = DictationPrompt(key.take(6).joinToString("|"), language)
                val now = ZonedDateTime.parse(row.getString("at"))
                val text = if (model == 0L) row.optString("transcript", prompt.phrase) else {
                    val name = row.getString("audio")
                    require(File(name).name == name)
                    val pcm = samples(File(folder, name))
                    val first = if (args.getOrNull(2) == "--reuse-first") row.getString("first")
                        else decode(model, pcm, language)
                    row.put("first", first)
                    val passes = JSONObject()
                    row.put("passes", passes)
                    reviewTime(language, first) { kind ->
                        TinyNative.review(model, pcm, kind).decodeToString().also { passes.put(kind.toString(), it) }
                    }
                }
                val report = prompt.evaluate(text, now, null, DayWindow.WAKING, 2500)
                if (key.size == 7) {
                    report.getJSONObject("expected").put("recurrence", key.last())
                    if (report.getJSONObject("actual").optString("recurrence") != key.last()) {
                        report.getJSONArray("differences").put("recurrence")
                    }
                }
                for (field in listOf("version", "transcript", "expected", "actual", "differences")) {
                    row.put(field, report.get(field))
                }
                out.write(row.toString())
                out.newLine()
                out.flush()
            }
        } finally {
            if (model != 0L) TinyNative.unload(model)
        }
    }
}
