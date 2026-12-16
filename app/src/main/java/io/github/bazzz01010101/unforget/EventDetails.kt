package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.Instant
import java.time.ZoneId

/** Show the original plan alongside the progress of this occurrence, without treating retries as alerts. */
internal fun Context.eventDetails(event: Reminder) = column().apply {
    val formatter = formats
    val zone = ZoneId.systemDefault()
    val base = Instant.ofEpochMilli(event.eventAt).atZone(event.scheduledZone ?: zone)
    setPadding(dp(20), dp(28), dp(20), dp(24))
    fill(label(formatter.title(event), SIZE_HEADLINE, INK, medium = true))
    gap(8)
    fill(label(formatter.dateTime(event.eventAt), SIZE_TITLE, INK))
    if (!event.recurrence.once) {
        gap(10)
        fill(label(formatter.recurrence(event.recurrence), SIZE_BODY, ACCENT, medium = true).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_repeat, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(ACCENT)
            compoundDrawablePadding = dp(8)
        })
    }
    gap(24)

    val rules = event.alerts.ifEmpty { listOf(AlertRule(event.advanceMinutes)) }
    val plan = rules.groupBy { it.at(base).toInstant().toEpochMilli() }.toSortedMap()
    fill(settingsCard(R.string.alert_list) {
        plan.entries.forEachIndexed { index, (scheduled, group) ->
            val past = index < event.alertIndex
            val current = index == event.alertIndex
            val ringing = current && event.fired
            val actual = when {
                ringing -> event.triggeredAt.takeIf { it > 0 } ?: scheduled
                current -> event.nextAlertAt
                else -> scheduled
            }
            val moved = actual / 60000 != scheduled / 60000
            val color = when {
                ringing -> ALERT
                past -> MUTED
                current -> ACCENT
                else -> INK
            }
            val caption = group.joinToString(" · ") { rule ->
                when {
                    rule.clock != null -> getString(if (rule.days == 1) R.string.eve_at else R.string.same_day_at,
                        rule.clock.format(formatter.clock))
                    rule.minutes == 0L -> getString(R.string.at_event)
                    else -> getString(R.string.before_event, formatter.duration(rule.minutes))
                }
            }
            val status = when {
                past -> getString(R.string.elapsed_alert)
                ringing -> getString(R.string.alert_fired)
                moved -> getString(R.string.alert_delayed)
                else -> null
            }
            if (index > 0) addDivider(dp(52))
            fill(row().apply {
                setPadding(dp(16), dp(12), dp(16), dp(12))
                addView(ImageView(context).apply {
                    setImageResource(when {
                        past -> R.drawable.ic_check
                        moved -> R.drawable.ic_snooze
                        else -> R.drawable.ic_alert_offset
                    })
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    imageTintList = ColorStateList.valueOf(color)
                }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(16) })
                weight(column().apply {
                    fill(label(formatter.dateTime(actual), SIZE_LARGE, color, medium = current))
                    gap(3)
                    if (moved) {
                        fill(label(status.orEmpty(), SIZE_BODY, MUTED))
                        val original = getString(R.string.original_alert, formatter.dateTime(scheduled))
                        fill(label("$original · $caption", SIZE_BODY, MUTED))
                    } else {
                        fill(label(listOfNotNull(status, caption).joinToString(" · "), SIZE_BODY, MUTED))
                    }
                })
            })
        }
    })
}
