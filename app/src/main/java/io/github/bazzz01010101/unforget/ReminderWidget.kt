package io.github.bazzz01010101.unforget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.widget.RemoteViews

class ReminderWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val widget = RemoteViews(context.packageName, R.layout.reminder_widget)
        val localized = context.localized()
        widget.setContentDescription(R.id.widget_voice, localized.getString(R.string.widget_voice))
        widget.setContentDescription(R.id.widget_open, localized.getString(R.string.widget_open))
        widget.setContentDescription(R.id.widget_timer, localized.getString(R.string.widget_timer))
        bind(context, widget, R.id.widget_voice, EditorActivity.intent(context, voice = true))
        bind(context, widget, R.id.widget_open, Intent(context, MainActivity::class.java))
        bind(context, widget, R.id.widget_timer, Intent(context, QuickTimersActivity::class.java))
        manager.updateAppWidget(ids, widget)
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
