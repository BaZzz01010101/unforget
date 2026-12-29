package io.github.bazzz01010101.unforget

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.sin

/** Brief, tapered earcons at the system playback level. Called on the main thread. */
internal object VoiceCue {
    private const val RATE = 24000
    private var current: AudioTrack? = null

    fun samples(cue: Int): ShortArray {
        val (start, end) = when (cue) {
            1 -> 580 to 860
            2 -> 1020 to 560
            3 -> 880 to 880
            else -> return ShortArray(0)
        }
        val count = RATE * 110 / 1000
        return ShortArray(count) { i ->
            val t = i.toDouble() / RATE
            val x = i.toDouble() / (count - 1)
            val phase = 2 * PI * t * (start + (end - start) * x / 2)
            val wave = sin(phase) + if (cue == 3) 0.3 * sin(phase * 2) else 0.0
            (16000 * wave * minOf(1.0, x * 12) * (1 - x) * (1 - x)).toInt().toShort()
        }
    }

    fun play(cue: Int, volume: Int) {
        current?.release()
        current = null
        if (volume <= 0 || cue == 0) return
        // A missing audio output must never interrupt dictation.
        try {
            val pcm = samples(cue)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            current = track
            check(track.write(pcm, 0, pcm.size) == pcm.size)
            check(track.setVolume(volume.coerceAtMost(100) / 100f) == AudioTrack.SUCCESS)
            track.play()
            Handler(Looper.getMainLooper()).postDelayed({
                if (current === track) {
                    track.release()
                    current = null
                }
            }, 600)
        } catch (_: RuntimeException) {
            current?.release()
            current = null
        }
    }
}
