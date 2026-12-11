package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

internal data class DeliveryOption(val label: String, val status: String, val allowed: Boolean, val settings: Intent)

internal fun Activity.deliveryOptions(): List<DeliveryOption> {
    val manager = getSystemService(NotificationManager::class.java)
    val alarms = ReminderAlarms(this)
    val appEnabled = manager.areNotificationsEnabled()
    val channel = manager.getNotificationChannel(alarms.channelId())
    val channelBlocked = channel?.importance == NotificationManager.IMPORTANCE_NONE
    val notifications = if (appEnabled && channelBlocked) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, channel.id)
    } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    val status = when {
        !appEnabled -> "Уведомления запрещены"
        channelBlocked -> "Канал напоминаний выключен"
        else -> "Уведомления разрешены"
    }
    val packageUri = Uri.parse("package:$packageName")
    return buildList {
        add(DeliveryOption("Доставка напоминаний", status, appEnabled && !channelBlocked,
            notifications.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)))
        if (Build.VERSION.SDK_INT >= 31) {
            val allowed = alarms.hasExactAccess()
            add(DeliveryOption("Точные сигналы", if (allowed) "Разрешены" else "Нет доступа", allowed,
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val allowed = manager.canUseFullScreenIntent()
            add(DeliveryOption("Полноэкранные сигналы", if (allowed) "Разрешены" else "Нет доступа", allowed,
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri)))
        }
    }
}

internal fun Activity.missingDelivery() = deliveryOptions().filterNot { it.allowed }.map {
    if (it.label == "Доставка напоминаний") "уведомления" else it.label.lowercase()
}

internal fun Activity.showDeliverySettings() {
    val options = deliveryOptions()
    openDeliveryOption(options.firstOrNull { !it.allowed } ?: options.first())
}

internal fun Activity.openDeliveryOption(option: DeliveryOption) {
    try {
        startActivity(option.settings)
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            message("Системная настройка недоступна")
        }
    }
}
