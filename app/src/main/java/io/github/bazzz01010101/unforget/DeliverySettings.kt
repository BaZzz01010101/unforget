package io.github.bazzz01010101.unforget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

internal fun Activity.missingDelivery(): List<String> {
    val notifications = getSystemService(NotificationManager::class.java)
    val exact = ReminderAlarms(this).hasExactAccess()
    return buildList {
        if (!notifications.areNotificationsEnabled()) add("уведомления")
        if (!exact) add("точные сигналы")
        if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) add("полноэкранные сигналы")
    }
}

internal fun Activity.showDeliverySettings() {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED && !getSharedPreferences("MainActivity", Activity.MODE_PRIVATE).getBoolean("asked", false)) {
        getSharedPreferences("MainActivity", Activity.MODE_PRIVATE).edit().putBoolean("asked", true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        return
    }
    val packageUri = Uri.parse("package:$packageName")
    val notifications = getSystemService(NotificationManager::class.java)
    val options = mutableListOf(Triple("Уведомления", notifications.areNotificationsEnabled(),
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)))
    if (Build.VERSION.SDK_INT >= 31) {
        options += Triple("Точные сигналы", ReminderAlarms(this).hasExactAccess(),
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri))
    }
    if (Build.VERSION.SDK_INT >= 34) {
        options += Triple("Полноэкранные сигналы", notifications.canUseFullScreenIntent(),
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri))
    }
    val content = column().apply { setPadding(0, dp(8), 0, 0) }
    val dialog = AlertDialog.Builder(this).setTitle("Доставка напоминаний").setView(content)
        .setNegativeButton("Закрыть", null).create()
    for ((name, granted, settings) in options) {
        val line = line(name, if (granted) "Включено" else "Выключено") {
            dialog.dismiss()
            try { startActivity(settings) } catch (_: ActivityNotFoundException) {
                message("Настройка недоступна на этом устройстве")
            }
        }
        line.view.setPadding(dp(24), dp(10), dp(24), dp(10))
        line.valueColor(if (granted) MUTED else ALERT)
        content.fill(line.view)
    }
    dialog.show()
}
