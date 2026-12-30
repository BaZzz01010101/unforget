package io.github.bazzz01010101.unforget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import android.view.View
import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId

class VoiceWidget : ReminderWidget()
class AgendaWidget : ReminderWidget()

// Called on the alarm delivery path. Keep only the three visible rows, preserving
// the store order for simultaneous reminders, even when given a full snapshot.
internal fun List<Reminder>.widgetAgenda(): List<Reminder> {
    val rows = ArrayList<Reminder>(3)
    for (event in this) {
        if (event.list != EventList.ACTIVE) continue
        if (rows.size == 3 && event.nextAlertAt >= rows.last().nextAlertAt) continue
        if (rows.size == 3) rows.removeAt(2)
        var index = rows.size
        while (index > 0 && rows[index - 1].nextAlertAt > event.nextAlertAt) index--
        rows.add(index, event)
    }
    return rows
}

private inline fun safelyUpdateWidget(update: () -> Unit) {
    try {
        update()
    } catch (e: Exception) {
        android.util.Log.w("Unforget", "Widget update failed", e)
    }
}

open class ReminderWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WIDGET_TICK) {
            super.onReceive(context, intent)
            return
        }
        safelyUpdateWidget {
            val manager = AppWidgetManager.getInstance(context)
            onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, javaClass)))
        }
    }

    override fun onDisabled(context: Context) {
        if (javaClass == ReminderWidget::class.java) safelyUpdateWidget { context.scheduleWidgetTick(null) }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        safelyUpdateWidget { update(context, manager, ids, null) }
    }

    internal fun update(context: Context, manager: AppWidgetManager, ids: IntArray, records: List<Reminder>?,
                        newOptions: Bundle? = null) {
        if (ids.isEmpty()) return
        if (this is VoiceWidget) {
            manager.updateAppWidget(ids, controls(context, R.layout.voice_widget))
            return
        }
        val events = records ?: ReminderStore(context).all()
        val agenda = if (this is AgendaWidget) events.widgetAgenda() else emptyList()
        val face = if (this is AgendaWidget) null else {
            val status = events.widgetStatus(System.currentTimeMillis(), ZoneId.systemDefault())
            safelyUpdateWidget { context.scheduleWidgetTick(status.refreshAt) }
            WidgetFace(context.localized(), status)
        }
        for (id in ids) safelyUpdateWidget {
            val options = newOptions ?: manager.getAppWidgetOptions(id)
            manager.updateAppWidget(id, views(context, options, agenda, face))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle
    ) {
        safelyUpdateWidget { update(context, manager, intArrayOf(appWidgetId), null, newOptions) }
    }

    @Suppress("DEPRECATION")
    private fun views(context: Context, options: Bundle, upcoming: List<Reminder>, face: WidgetFace?): RemoteViews {
        fun render(width: Int, height: Int): RemoteViews {
            if (face == null) return agenda(context.localized(), height, upcoming)
            return controls(context, layout(width, height)).also(face::applyTo)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            // RemoteViews accepts at most 16 size variants.
            if (sizes != null && sizes.size in 1..16) {
                return RemoteViews(sizes.associateWith { render(it.width.toInt(), it.height.toInt()) })
            }
        }

        // Older launchers report the bounds across both screen orientations.
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeight)
        val portrait = render(minWidth, maxHeight)
        if (minHeight == maxHeight && minWidth == maxWidth) return portrait
        return RemoteViews(render(maxWidth, minHeight), portrait)
    }

    private fun agenda(context: Context, height: Int, events: List<Reminder>): RemoteViews {
        val widget = controls(context, R.layout.agenda_widget)
        val rows = intArrayOf(R.id.agenda_0, R.id.agenda_1, R.id.agenda_2)
        val titles = intArrayOf(R.id.title_0, R.id.title_1, R.id.title_2)
        val clocks = intArrayOf(R.id.left_0, R.id.left_1, R.id.left_2)
        val count = ((height - 56) / maxOf(27f, 20 * context.resources.configuration.fontScale)).toInt().coerceIn(1, 3)
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val formats = context.formats
        widget.setTextViewText(R.id.agenda_empty, context.getString(R.string.empty_list))
        widget.setViewVisibility(R.id.agenda_empty, if (events.isEmpty()) View.VISIBLE else View.GONE)
        bind(context, widget, R.id.agenda_empty, Intent(context, MainActivity::class.java))
        for (i in rows.indices) {
            val event = events.getOrNull(i).takeIf { i < count }
            widget.setViewVisibility(rows[i], if (event == null) View.GONE else View.VISIBLE)
            val remaining = (event?.nextAlertAt ?: now) - now
            val running = remaining in 1 until 86_400_000L
            widget.setViewVisibility(clocks[i], if (running) View.VISIBLE else View.GONE)
            widget.setChronometerCountDown(clocks[i], true)
            widget.setChronometer(clocks[i], elapsed + remaining, null, running)
            if (event == null) continue
            val time = Instant.ofEpochMilli(event.nextAlertAt).atZone(ZoneId.systemDefault())
            val whenText = if (running) formats.clock.format(time) else formats.dateTime(event.nextAlertAt)
            widget.setTextViewText(titles[i], "$whenText · ${formats.title(event)}")
            bind(context, widget, rows[i], AlertActivity.intent(context, event.id, true).setAction("agenda:${event.id}"))
        }
        return widget
    }

    private fun layout(width: Int, height: Int): Int = when {
        width <= 0 || height <= 0 -> R.layout.reminder_widget
        maxOf(width, height) < 144 -> R.layout.reminder_widget_compact
        height > width -> R.layout.reminder_widget_vertical
        else -> R.layout.reminder_widget
    }

    private fun controls(context: Context, layout: Int): RemoteViews {
        val widget = RemoteViews(context.packageName, layout)
        val localized = context.localized()
        if (layout != R.layout.voice_widget) {
            if (layout == R.layout.agenda_widget)
                widget.setContentDescription(R.id.widget_open, localized.getString(R.string.widget_open))
            bind(context, widget, R.id.widget_open, Intent(context, MainActivity::class.java))
        }
        if (layout == R.layout.reminder_widget_compact) return widget
        val dark = Preferences(context).darkIcons
        widget.setImageViewResource(R.id.widget_voice, if (dark) R.drawable.ic_widget_voice_dark else R.drawable.ic_widget_voice)
        widget.setContentDescription(R.id.widget_voice, localized.getString(R.string.widget_voice))
        bind(context, widget, R.id.widget_voice, EditorActivity.intent(context, voice = true))
        if (layout == R.layout.voice_widget) return widget
        widget.setImageViewResource(R.id.widget_timer, if (dark) R.drawable.ic_widget_timer_dark else R.drawable.ic_widget_timer)
        widget.setContentDescription(R.id.widget_timer, localized.getString(R.string.widget_timer))
        bind(context, widget, R.id.widget_timer, Intent(context, QuickTimersActivity::class.java))
        return widget
    }

    private fun bind(context: Context, widget: RemoteViews, button: Int, intent: Intent) {
        val operation = PendingIntent.getActivity(
            context, button, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        widget.setOnClickPendingIntent(button, operation)
    }
}

internal fun Context.refreshWidgets(eventsOnly: Boolean = false, records: List<Reminder>? = null) {
    // A launcher failure must never interfere with scheduling an alarm.
    val providers = if (eventsOnly) listOf(AgendaWidget(), ReminderWidget()) else listOf(AgendaWidget(), ReminderWidget(), VoiceWidget())
    for (provider in providers) safelyUpdateWidget {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, provider.javaClass))
        provider.update(this, manager, ids, records)
    }
}

internal fun Context.refreshLanguage() {
    refreshWidgets()
    ReminderAlarms(this).refreshNotifications()
}
