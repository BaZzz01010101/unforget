package io.github.bazzz01010101.unforget

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal fun reviewTime(language: String, first: String, decode: (Int) -> String): String =
    when (language) {
        "ru" -> RussianTimeReview.review(first, decode)
        "en" -> EnglishTimeReview.review(first, decode)
        else -> first
    }

internal object TinyNative {
    init { System.loadLibrary("ufvoice") }
    external fun load(model: String, vad: String): Long
    external fun start(model: Long, language: String): Long
    external fun step(session: Long, pcm: FloatArray?): ByteArray
    external fun review(model: Long, pcm: FloatArray, kind: Int): ByteArray
    external fun close(session: Long)
    external fun unload(model: Long)
}

internal class Transcript {
    private val committed = StringBuilder()
    private var partial = ""
    var lastWordMs = 0L
        private set

    private fun append(target: StringBuilder, words: JSONArray) {
        for (i in 0 until words.length()) {
            val word = words.getJSONObject(i)
            if (target.isNotEmpty() && !word.optBoolean("join")) target.append(' ')
            target.append(word.getString("text"))
            lastWordMs = maxOf(lastWordMs, (word.getDouble("end") * 1000).toLong())
        }
    }

    fun accept(json: String): String {
        val events = JSONArray(json)
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            when (e.getString("type")) {
                "commit", "replace" -> {
                    if (e.getString("type") == "replace") committed.clear()
                    append(committed, e.getJSONArray("words"))
                    partial = ""
                }
                "partial" -> {
                    val pending = StringBuilder()
                    append(pending, e.getJSONArray("open"))
                    append(pending, e.getJSONArray("tail"))
                    partial = pending.toString()
                }
            }
        }
        return listOf(committed.toString(), partial).filter { it.isNotBlank() }.joinToString(" ")
    }

    fun finalText() = committed.toString().trim()
}

// Only this executor touches the Rust handles, including delayed release.
internal object TinyEngine {
    private val worker = ScheduledThreadPoolExecutor(1)
    private var model = 0L
    private var generation = 0L

    private fun asset(app: Context, name: String): String {
        val dest = File(app.noBackupFilesDir, name)
        if (!dest.exists()) {
            val temp = File(dest.parentFile, "$name.tmp")
            app.assets.open(name).use { stream ->
                temp.outputStream().use { stream.copyTo(it) }
            }
            check(temp.renameTo(dest))
        }
        return dest.path
    }

    private fun loadModel(app: Context) {
        if (model == 0L) {
            model = TinyNative.load(asset(app, "en-ru-uk.tzf"), asset(app, "silero_vad.onnx"))
            check(model != 0L)
        }
    }

    private fun releaseLater(run: Long) {
        worker.schedule({
            if (run == generation && model != 0L) {
                TinyNative.unload(model)
                model = 0L
            }
        }, 60, TimeUnit.SECONDS)
    }

    internal data class Review(val text: String, val passes: Int, val elapsedMs: Long)

    private fun review(first: String, language: String, cancelled: () -> Boolean, samples: () -> FloatArray): Review {
        val start = SystemClock.elapsedRealtime()
        val pcm by lazy(samples)
        var passes = 0
        val text = reviewTime(language, first) { kind ->
            if (cancelled()) "" else {
                passes++
                TinyNative.review(model, pcm, kind).decodeToString()
            }
        }
        return Review(text, passes, SystemClock.elapsedRealtime() - start)
    }

    // One clip per task so a real microphone session can run between clips.
    fun replay(app: Context, pcm: FloatArray, cancelled: () -> Boolean) = worker.submit<Pair<String, Review>> {
        val run = ++generation
        var session = 0L
        try {
            check(!cancelled())
            loadModel(app)
            session = TinyNative.start(model, "ru")
            check(session != 0L)
            val text = Transcript()
            for (offset in pcm.indices step 1600) {
                check(!cancelled())
                val chunk = pcm.copyOfRange(offset, minOf(offset + 1600, pcm.size))
                text.accept(TinyNative.step(session, chunk).decodeToString())
            }
            text.accept(TinyNative.step(session, null).decodeToString())
            val first = text.finalText()
            first to review(first, "ru", cancelled) { pcm }
        } finally {
            if (session != 0L) TinyNative.close(session)
            releaseLater(run)
        }
    }.get()

    fun recognize(app: Context, language: String, job: VoiceJob) {
        worker.execute {
            if (job.cancelled) return@execute
            val run = ++generation
            var session = 0L
            try {
                val start = SystemClock.elapsedRealtime()
                val cold = model == 0L
                loadModel(app)
                if (job.cancelled) return@execute
                session = TinyNative.start(model, language)
                check(session != 0L)
                val load = SystemClock.elapsedRealtime() - start
                val text = Transcript()
                var previous = ""
                val recording = ArrayList<FloatArray>()
                var samples = 0
                var lastLoud = 0
                var first = -1L
                var peak = 0L
                while (!job.cancelled) {
                    val chunk = job.next() ?: break
                    recording.add(chunk)
                    samples += chunk.size
                    val ms = samples / 16
                    if (chunk.any { kotlin.math.abs(it) > 0.045f }) lastLoud = ms
                    val live = text.accept(TinyNative.step(session, chunk).decodeToString())
                    if (live != previous) {
                        if (first < 0 && live.isNotBlank()) first = job.elapsed()
                        previous = live
                        job.partial(live)
                    }
                    peak = maxOf(peak, Debug.getNativeHeapAllocatedSize())
                    // Allow pauses inside a multi-sentence command. Never cut off queued speech.
                    val pause = ms - text.lastWordMs
                    if (job.caughtUp() && (if (text.lastWordMs == 0L) ms >= 15000
                        else pause >= job.pauseMs && (ms - lastLoud >= 600 || pause >= job.pauseMs + 2500))) {
                        job.stop()
                    }
                }
                if (job.cancelled) return@execute
                val finish = job.elapsed()
                text.accept(TinyNative.step(session, null).decodeToString())
                val firstText = text.finalText()
                val checked = review(firstText, language, { job.cancelled }) {
                    val audio = FloatArray(samples)
                    var offset = 0
                    for (chunk in recording) {
                        chunk.copyInto(audio, offset)
                        offset += chunk.size
                    }
                    audio
                }
                if (job.cancelled) return@execute
                val result = checked.text
                DeliveryLog.record(app, "VOICE_RESULT lang=$language cold=$cold loadMs=$load firstTextMs=$first " +
                    "audioMs=${samples / 16} finalMs=${job.elapsed() - finish} totalMs=${job.elapsed()} " +
                    "reviewMs=${checked.elapsedMs} passes=${checked.passes} corrected=${result != firstText} " +
                    "nativeHeapKiB=${peak / 1024} empty=${result.isEmpty()}")
                job.complete(result)
            } catch (e: Exception) {
                job.fail(e)
            } catch (e: LinkageError) {
                job.fail(e)
            } finally {
                if (session != 0L) TinyNative.close(session)
                releaseLater(run)
            }
        }
    }
}
