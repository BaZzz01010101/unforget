package io.github.bazzz01010101.unforget

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// Capture starts independently of model extraction. At most 60 s of mono audio, in RAM only.
internal class VoiceJob(
    private val app: Context, val pauseMs: Int, private val clip: SpeechClip? = null,
    val level: (Float) -> Unit,
    val ready: () -> Unit, val partial: (String) -> Unit, val finishing: () -> Unit,
    val complete: (String) -> Unit, val failed: () -> Unit
) {
    private val started = SystemClock.elapsedRealtime()
    private val chunks = ArrayBlockingQueue<FloatArray>(601)
    @Volatile private var stopping = false
    @Volatile private var ended = false
    @Volatile var cancelled = false
        private set

    fun elapsed() = SystemClock.elapsedRealtime() - started
    fun caughtUp() = chunks.isEmpty()

    fun next(): FloatArray? {
        while (!cancelled) {
            if (ended && chunks.isEmpty()) return null
            chunks.poll(150, TimeUnit.MILLISECONDS)?.let { return it }
        }
        return null
    }

    @Synchronized fun stop() {
        if (!stopping && !cancelled) {
            stopping = true
            finishing()
        }
    }

    fun cancel() {
        cancelled = true
        chunks.clear()
    }

    fun fail(error: Throwable) {
        if (cancelled) return
        cancel()
        DeliveryLog.record(app, "VOICE_FAILED elapsedMs=${elapsed()}", error = error)
        failed()
    }

    @SuppressLint("MissingPermission") // The activity requests RECORD_AUDIO before starting the job.
    fun start(language: String) {
        thread(name = "VoiceCapture") {
            var mic: AudioRecord? = null
            try {
                val mono = AudioFormat.CHANNEL_IN_MONO
                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val min = AudioRecord.getMinBufferSize(16000, mono, encoding)
                check(min > 0)
                if (cancelled) return@thread
                mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, mono, encoding, maxOf(min, 32000))
                mic.startRecording()
                check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                DeliveryLog.record(app, "VOICE_MIC readyMs=${elapsed()}")
                ready()
                val meter = SpeechLevel()
                val buffer = ShortArray(1600)
                var frames = 0
                while (!stopping && !cancelled && frames < 600) {
                    val n = mic.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    check(n > 0)
                    clip?.append(buffer, n)
                    val chunk = FloatArray(n) { buffer[it] / 32768f }
                    chunks.add(chunk)
                    if (!cancelled && !stopping) level(meter.measure(chunk))
                    frames++
                }
                stop()
            } catch (e: Exception) {
                fail(e)
            } finally {
                mic?.release()
                ended = true
            }
        }
        TinyEngine.recognize(app, language, this)
    }
}
