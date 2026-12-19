package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun Context.eventDetails(event: Reminder) = column().apply {
    val formatter = formats
    val zone = ZoneId.systemDefault()
    fun local(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone)
    val at = local(event.eventAt)
    val side = dp(maxOf(20, (resources.configuration.screenWidthDp - 440) / 2))
    setPadding(side, 0, side, dp(18))

    // Take the spare height, but keep the full content scrollable on short screens.
    addView(column().apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(28), 0, dp(28))
        fill(label(formatter.title(event), SIZE_HEADLINE, INK, medium = true).apply {
            gravity = Gravity.CENTER
            isAccessibilityHeading = true
        })
        gap(14)
        fill(label(formatter.eventDay(at.toLocalDate()), SIZE_TITLE, INK).apply { gravity = Gravity.CENTER })
        gap(4)
        fill(label(formatter.clock.format(at), 34f, ACCENT, medium = true).apply { gravity = Gravity.CENTER })
        gap(22)

        // The longest row sets a shared width. Center the block, not the individual lines.
        addView(column().apply {
            if (!event.recurrence.once) {
                val description = formatter.recurrence(event.recurrence)
                addView(detailRow(R.drawable.ic_repeat, R.string.repeat_section, listOf(description)), -2, -2)
                gap(12)
            }
            val reminders = alertDescriptions(event, at, formatter)
            addView(detailRow(R.drawable.ic_alert_offset, R.string.alert_list, reminders), -2, -2)
        }, LinearLayout.LayoutParams(-2, -2))
    }, LinearLayout.LayoutParams(-1, -2, 1f))

    val upcoming = event.upcomingEvents(Instant.now(), zone)
    if (upcoming.isNotEmpty()) {
        fill(label(getString(R.string.upcoming_events), SIZE_BODY, MUTED, medium = true).apply {
            isAccessibilityHeading = true
        })
        gap(8)
        fill(detailPairs(upcoming.map { millis ->
            val next = local(millis)
            formatter.eventDay(next.toLocalDate()) to formatter.clock.format(next)
        }, SIZE_BODY, 8))
    }

    val history = buildList {
        if (event.createdAt > 0) add(getString(R.string.event_created) to formatter.historyTime(local(event.createdAt)))
        if (event.editedAt > 0) add(getString(R.string.event_edited) to formatter.historyTime(local(event.editedAt)))
    }
    if (history.isNotEmpty()) {
        if (upcoming.isNotEmpty()) gap(20)
        addDivider()
        gap(12)
        fill(detailPairs(history, SIZE_SMALL, 4))
    }
}

/** A separate icon column keeps all continuations aligned with the first line of text. */
private fun Context.detailRow(icon: Int, heading: Int, lines: List<String>) = row().apply {
    gravity = Gravity.TOP or Gravity.START
    isBaselineAligned = false
    val descriptions = column()
    val labels = lines.map { line ->
        label(line.replace(" · ", "\u00a0· "), SIZE_BODY, MUTED).apply {
            includeFontPadding = false
            gravity = Gravity.START
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
    }
    val slot = dp(20)
    addView(ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(MUTED)
        contentDescription = getString(heading)
        isAccessibilityHeading = true
    }, LinearLayout.LayoutParams(slot, slot).apply {
        topMargin = ((labels.first().lineHeight - slot) / 2).coerceAtLeast(0)
        marginEnd = dp(9)
    })
    for ((index, text) in labels.withIndex()) {
        if (index > 0) descriptions.gap(7)
        descriptions.addView(text, LinearLayout.LayoutParams(-2, -2))
    }
    addView(descriptions, LinearLayout.LayoutParams(-2, -2))
}

/** Stack the whole group if even one pair would wrap at the current font size. */
private fun Context.detailPairs(entries: List<Pair<String, String>>, size: Float, spacing: Int) =
    object : LinearLayout(this) {
        private val rows = entries.map { (caption, value) ->
            row().apply {
                addView(label(caption, size, MUTED), -2, -2)
                addView(label(value, size, MUTED), -2, -2)
            }
        }

        init {
            orientation = VERTICAL
            rows.forEachIndexed { index, pair ->
                if (index > 0) gap(spacing)
                fill(pair)
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = MeasureSpec.getSize(widthMeasureSpec) - context.dp(14)
            val stack = rows.any { pair ->
                (pair.getChildAt(0) as TextView).naturalWidth() +
                    (pair.getChildAt(1) as TextView).naturalWidth() > available
            }
            for (pair in rows) {
                pair.orientation = if (stack) VERTICAL else HORIZONTAL
                (pair.getChildAt(0).layoutParams as LayoutParams).apply {
                    width = if (stack) LayoutParams.MATCH_PARENT else 0
                    weight = if (stack) 0f else 1f
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

private fun Context.alertDescriptions(event: Reminder, at: ZonedDateTime, formatter: ReminderText): List<String> {
    val base = at.withZoneSameInstant(event.scheduledZone ?: at.zone)
    val rules = event.alerts.ifEmpty { listOf(AlertRule(event.advanceMinutes)) }
    return rules.deadlines(base).mapIndexed { index, scheduled ->
        val current = index == event.alertIndex
        val ringing = current && event.fired
        val actual = when {
            ringing -> event.triggeredAt.takeIf { it > 0 } ?: scheduled
            current -> event.nextAlertAt
            else -> scheduled
        }
        val moved = actual / 60000 != scheduled / 60000
        val signal = Instant.ofEpochMilli(actual).atZone(at.zone)
        val status = when {
            index < event.alertIndex -> getString(R.string.elapsed_alert)
            ringing -> getString(R.string.alert_fired)
            moved -> getString(R.string.alert_delayed)
            else -> null
        }
        val clock = formatter.clock.format(signal)
        val caption = when {
            moved -> formatter.dateTime(actual)
            signal.toLocalDate() == at.toLocalDate().minusDays(1) -> getString(R.string.eve_at, clock)
            signal.toLocalDate() != at.toLocalDate() -> formatter.dateTime(actual)
            actual == event.eventAt -> formatter.atEvent()
            else -> formatter.beforeEvent(Duration.between(signal, at).toMinutes()) + " · " + clock
        }
        val summary = listOfNotNull(status, caption).joinToString(" · ")
        if (moved) summary + "\n" + getString(R.string.original_alert, formatter.dateTime(scheduled)) else summary
    }
}
