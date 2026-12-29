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

    const val COUNT = 8

    // Keep the original three IDs and waveforms stable across upgrades.
    fun samples(cue: Int): ShortArray {
        if (cue in 4..COUNT) return extraCue(cue)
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

    private fun extraCue(cue: Int): ShortArray {
        val durationMs = when (cue) {
            4 -> 68
            5 -> 145
            6 -> 135
            7 -> 90
            else -> 150
        }
        val count = RATE * durationMs / 1000
        return ShortArray(count) { i ->
            val t = i.toDouble() / RATE
            val x = i.toDouble() / (count - 1)
            val phase = 2 * PI * t
            val wave = when (cue) {
                4 -> sin(phase * 610) + 0.45 * sin(phase * 1460) * (1 - x)
                5 -> sin(phase * 1100) + 0.26 * sin(phase * 2480)
                6 -> sin(phase * 385) + 0.22 * sin(phase * 770)
                7 -> sin(phase * (420 + 670 * x))
                else -> sin(phase * 720) * (1 - x) + sin(phase * 970) * x
            }
            val attack = minOf(1.0, t * if (cue == 6) 65 else 240)
            val envelope = attack * (1 - x) * if (cue == 4 || cue == 7) (1 - x) else 1.0
            (13500 * wave * envelope).toInt().toShort()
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
