package io.github.bazzz01010101.unforget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.sqrt

/** Level meter only. Capture and recognition always use the original samples. */
internal class SpeechLevel {
    private var peak = 0.006f
    private var floor = 0.00015f

    fun measure(pcm: FloatArray): Float {
        if (pcm.isEmpty()) return 0f
        var energy = 0f
        for (sample in pcm) energy += sample * sample
        val rms = sqrt(energy / pcm.size)
        // Follow quiet background slowly, but recover quickly after a loud sound.
        floor += (rms.coerceIn(0.0001f, 0.003f) - floor) * if (rms < floor) 0.35f else 0.025f
        peak = maxOf(0.003f, peak * 0.92f, rms)
        val gate = floor * 1.6f
        return sqrt(((rms - gate).coerceAtLeast(0f) / maxOf(0.003f, peak - gate)).coerceAtMost(1f))
    }
}

/** Short history of 100 ms microphone readings, indexed by monotonic time. */
internal class WaveHistory {
    private val times = LongArray(6)
    private val levels = FloatArray(6)
    private var head = 0

    fun push(now: Long, level: Float) {
        head = (head + 1) % levels.size
        times[head] = now
        levels[head] = level
    }

    fun height(now: Long, distance: Int): Float {
        val time = now - distance * 50L
        var index = head
        repeat(levels.size) {
            val age = time - times[index]
            val previous = (index + levels.size - 1) % levels.size
            if (age >= 0) {
                val start = if (times[index] - times[previous] < 250) levels[previous] else 0f
                val t = (age / 90f).coerceAtMost(1f)
                val decay = ((260 - age) / 140f).coerceIn(0f, 1f)
                val value = start + (levels[index] - start) * t * t * (3 - 2 * t)
                return value * decay * (1f - distance * 0.21f)
            }
            index = previous
        }
        return 0f
    }
}

internal const val WAVE_COLOR = 0xff008579.toInt()

internal class VoiceWave(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WAVE_COLOR }
    private val history = WaveHistory()
    private var lastSound = -1000L
    private var finishing: Long? = null
    private var latest = 0f

    fun level(value: Float) {
        if (finishing != null) return
        val now = SystemClock.uptimeMillis()
        latest = value
        history.push(now, value)
        if (value > 0) lastSound = now
        invalidate()
    }

    fun finish() {
        finishing = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val animate = ValueAnimator.areAnimatorsEnabled()
        val elapsed = finishing?.let { now - it }
        val step = minOf(width / 7f, context.dp(24).toFloat())
        val radius = step * 0.25f
        val cy = height / 2f
        for (i in -3..3) {
            val x = width / 2f + step * i
            val level = when {
                elapsed != null && !animate -> 0f
                elapsed != null -> {
                    val pulse = (1f - abs(elapsed - (i + 3) * 55L - 105L) / 105f).coerceAtLeast(0f)
                    0.6f * pulse * pulse
                }
                !animate -> latest * (1f - abs(i) * 0.21f)
                else -> history.height(now, abs(i))
            }
            val half = radius + (cy - radius) * level
            canvas.drawRoundRect(x - radius, cy - half, x + radius, cy + half, radius, radius, paint)
        }
        val active = if (elapsed == null) now - lastSound < 450 else elapsed < 560
        if (animate && active) postInvalidateOnAnimation()
    }
}
