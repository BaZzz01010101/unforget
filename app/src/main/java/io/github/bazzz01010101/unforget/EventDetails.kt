package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.LinearLayout
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun Context.eventDetails(event: Reminder) = column().apply {
    val formatter = formats
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(event.eventAt).atZone(zone)
    setPadding(dp(24), 0, dp(24), dp(20))

    // Take the spare height, but keep the full content scrollable on short screens.
    addView(column().apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(32), 0, dp(32))
        fill(label(formatter.title(event), SIZE_HEADLINE, INK, medium = true).apply {
            gravity = Gravity.CENTER
            isAccessibilityHeading = true
        })
        gap(14)
        fill(label(formatter.eventDay(at.toLocalDate()), SIZE_TITLE, INK).apply { gravity = Gravity.CENTER })
        gap(4)
        fill(label(formatter.clock.format(at), 34f, ACCENT, medium = true).apply { gravity = Gravity.CENTER })
        if (!event.recurrence.once) {
            gap(12)
            addView(label(formatter.recurrence(event.recurrence), SIZE_BODY, MUTED).apply {
                gravity = Gravity.CENTER
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_repeat, 0, 0, 0)
                compoundDrawableTintList = ColorStateList.valueOf(MUTED)
                compoundDrawablePadding = dp(6)
            }, LinearLayout.LayoutParams(-2, -2))
        }
    }, LinearLayout.LayoutParams(-1, -2, 1f))

    addDivider()
    gap(14)
    fill(label(getString(R.string.alert_list), SIZE_BODY, MUTED, medium = true).apply {
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alert_offset, 0, 0, 0)
        compoundDrawableTintList = ColorStateList.valueOf(MUTED)
        compoundDrawablePadding = dp(8)
        isAccessibilityHeading = true
    })

    val base = at.withZoneSameInstant(event.scheduledZone ?: zone)
    val rules = event.alerts.ifEmpty { listOf(AlertRule(event.advanceMinutes)) }
    val plan = rules.map { it.at(base).toInstant().toEpochMilli() }.distinct().sorted()
    val rows = plan.mapIndexed { index, scheduled ->
        val current = index == event.alertIndex
        val ringing = current && event.fired
        val actual = when {
            ringing -> event.triggeredAt.takeIf { it > 0 } ?: scheduled
            current -> event.nextAlertAt
            else -> scheduled
        }
        val moved = actual / 60000 != scheduled / 60000
        val signal = Instant.ofEpochMilli(actual).atZone(zone)
        val status = when {
            index < event.alertIndex -> getString(R.string.elapsed_alert)
            ringing -> getString(R.string.alert_fired)
            moved -> getString(R.string.alert_delayed)
            else -> null
        }
        val caption = formatter.signalDay(signal, at, moved)
        val original = if (moved) getString(R.string.original_alert, formatter.dateTime(scheduled)) else null
        Triple(label(formatter.clock.format(signal), SIZE_BODY, MUTED), listOfNotNull(status, caption).joinToString(" · "), original)
    }
    val width = rows.maxOf { it.first.naturalWidth() } + dp(16)
    for ((time, caption, original) in rows) {
        gap(8)
        fill(row().apply {
            gravity = Gravity.TOP
            addView(time, LinearLayout.LayoutParams(width, -2))
            weight(column().apply {
                fill(label(caption, SIZE_BODY, MUTED))
                if (original != null) fill(label(original, SIZE_BODY, MUTED))
            })
        })
    }
}

private fun ReminderText.signalDay(signal: ZonedDateTime, event: ZonedDateTime, moved: Boolean): String? {
    if (signal.toLocalDate() != event.toLocalDate()) return date(signal.toLocalDate())
    if (moved) return null
    val minutes = Duration.between(signal, event).toMinutes()
    return if (minutes > 0) beforeEvent(minutes) else atEvent()
}
