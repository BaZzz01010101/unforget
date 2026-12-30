package io.github.bazzz01010101.unforget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.ZoneId

private const val HOUR = 3_600_000L
private const val MINUTE = 60_000L

internal data class WidgetStatus(
    val today: Int = 0,
    val countdown: Long? = null,
    val missed: Boolean = false,
    val arcMinutes: Int = 0,
    val refreshAt: Long? = null
)

// The store has one active record per task, regardless of its alerts or future repetitions.
internal fun List<Reminder>.widgetStatus(now: Long, zone: ZoneId): WidgetStatus {
    if (isEmpty()) return WidgetStatus()
    val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        .atStartOfDay(zone).toInstant().toEpochMilli()
    var next = Long.MAX_VALUE
    var count = 0
    var missed = false
    for (record in this) {
        if (record.list != EventList.ACTIVE) continue
        if (record.fired) missed = true
        if (record.nextAlertAt <= now) continue
        next = minOf(next, record.nextAlertAt)
        if (record.nextAlertAt < midnight) count++
    }
    if (next == Long.MAX_VALUE) return WidgetStatus()

    val remaining = next - now
    if (remaining >= HOUR) {
        // With a long retry interval, keep the missed badge even outside the final hour.
        val threshold = next - HOUR + 1
        val refresh = if (count == 0 && !missed) {
            val nextDay = Instant.ofEpochMilli(next).atZone(zone).toLocalDate().atStartOfDay(zone)
            minOf(nextDay.toInstant().toEpochMilli(), threshold)
        } else threshold
        return WidgetStatus(count, next.takeIf { missed }, missed, refreshAt = refresh)
    }
    val minutes = ((remaining + MINUTE - 1) / MINUTE).toInt()
    return WidgetStatus(count, next, missed, minutes, next - (minutes - 1) * MINUTE)
}

internal const val WIDGET_TICK = "io.github.bazzz01010101.unforget.WIDGET_TICK"

// Independent of reminder delivery. This alarm must never wake a sleeping device.
internal fun Context.scheduleWidgetTick(at: Long?) {
    val alarm = getSystemService(AlarmManager::class.java)
    val tick = PendingIntent.getBroadcast(this, 0,
        Intent(this, ReminderWidget::class.java).setAction(WIDGET_TICK), PendingIntent.FLAG_IMMUTABLE)
    if (at == null) {
        alarm.cancel(tick)
        return
    }
    if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
        try {
            alarm.setExact(AlarmManager.RTC, at, tick)
            return
        } catch (_: SecurityException) {
            // Access may have changed since the check.
        }
    }
    alarm.set(AlarmManager.RTC, at, tick)
}

internal class WidgetFace(private val context: Context, private val status: WidgetStatus) {
    private val dark = Preferences(context).darkIcons
    private val icon = drawIcon()
    private val base = status.countdown?.let { SystemClock.elapsedRealtime() + (it - System.currentTimeMillis()) }

    private fun drawIcon(): Bitmap {
        val size = context.dp(44)
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(size / 44f, size / 44f)
        context.getDrawable(R.drawable.ic_widget_open)!!.apply {
            setBounds(3, 3, 41, 41)
            draw(canvas)
        }
        if (status.arcMinutes > 0) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                strokeCap = Paint.Cap.ROUND
                color = context.getColor(if (dark) R.color.launcher_background else R.color.launcher_ink)
                alpha = 88
            }
            canvas.drawCircle(22f, 22f, 21f, paint)
            paint.color = context.getColor(R.color.launcher_pivot)
            canvas.drawArc(1f, 1f, 43f, 43f, -90f, -6f * status.arcMinutes, false, paint)
        }
        return image
    }

    fun applyTo(views: RemoteViews) = with(views) {
        setImageViewBitmap(R.id.widget_face, icon)
        val ink = context.getColor(if (dark) R.color.launcher_background else R.color.launcher_ink)
        val label = if (status.today > 0 && base == null) context.getString(R.string.widget_today, status.today) else null
        setTextViewText(R.id.widget_today, label)
        setTextColor(R.id.widget_today, ink)
        setViewVisibility(R.id.widget_today, if (label != null) View.VISIBLE else View.GONE)
        val clock = R.id.widget_countdown
        setChronometerCountDown(clock, true)
        setChronometer(clock, base ?: 0L, null, base != null)
        setInt(clock, "setBackgroundResource", if (status.missed) R.drawable.widget_missed else 0)
        setTextColor(clock, if (status.missed) context.getColor(R.color.widget_outline) else ink)
        setViewVisibility(clock, if (base != null) View.VISIBLE else View.GONE)
        val description = listOfNotNull(context.getString(R.string.widget_open), label,
            if (status.missed) context.getString(R.string.widget_missed) else null).joinToString(", ")
        setContentDescription(R.id.widget_open, description)
    }
}
