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

class ReminderWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, views(context, manager.getAppWidgetOptions(id)))
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle
    ) {
        manager.updateAppWidget(appWidgetId, views(context, newOptions))
    }

    @Suppress("DEPRECATION")
    private fun views(context: Context, options: Bundle): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            // RemoteViews accepts at most 16 size variants.
            if (sizes != null && sizes.size in 1..16) {
                return RemoteViews(sizes.associateWith { controls(context, layout(it.width.toInt(), it.height.toInt())) })
            }
        }

        // Older launchers report the bounds across both screen orientations.
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeight)
        val portrait = layout(minWidth, maxHeight)
        val landscape = layout(maxWidth, minHeight)
        if (portrait == landscape) return controls(context, portrait)
        return RemoteViews(controls(context, landscape), controls(context, portrait))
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
        widget.setContentDescription(R.id.widget_open, localized.getString(R.string.widget_open))
        bind(context, widget, R.id.widget_open, Intent(context, MainActivity::class.java))
        if (layout == R.layout.reminder_widget_compact) return widget
        widget.setContentDescription(R.id.widget_voice, localized.getString(R.string.widget_voice))
        widget.setContentDescription(R.id.widget_timer, localized.getString(R.string.widget_timer))
        bind(context, widget, R.id.widget_voice, EditorActivity.intent(context, voice = true))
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

internal fun Context.refreshLanguage() {
    val manager = AppWidgetManager.getInstance(this)
    val ids = manager.getAppWidgetIds(ComponentName(this, ReminderWidget::class.java))
    if (ids.isNotEmpty()) ReminderWidget().onUpdate(this, manager, ids)
    ReminderAlarms(this).refreshLanguage()
}
