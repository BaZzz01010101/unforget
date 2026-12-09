package io.github.bazzz01010101.unforget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class ReminderWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val widget = RemoteViews(context.packageName, R.layout.reminder_widget)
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
