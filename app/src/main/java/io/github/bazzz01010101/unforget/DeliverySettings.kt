package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** [problem] identifies the missing permission or setting in the list warning. */
internal data class DeliveryOption(val label: String, val status: String, val problem: String?, val settings: Intent) {
    val allowed get() = problem == null
}

internal fun Activity.deliveryOptions(): List<DeliveryOption> {
    val manager = getSystemService(NotificationManager::class.java)
    val alarms = ReminderAlarms(this)
    val appEnabled = manager.areNotificationsEnabled()
    val importance = alarms.channel()?.importance ?: NotificationManager.IMPORTANCE_HIGH
    // Below high importance the alert neither pops up nor opens over the lock screen; it waits in the list.
    val (status, problem) = when {
        !appEnabled -> getString(R.string.notifications_off) to getString(R.string.notifications_lower)
        importance == NotificationManager.IMPORTANCE_NONE -> getString(R.string.channel_off) to getString(R.string.notifications_lower)
        importance < NotificationManager.IMPORTANCE_HIGH -> getString(R.string.popup_off) to getString(R.string.popup_lower)
        else -> getString(R.string.allowed) to null
    }
    val notifications = if (appEnabled && problem != null) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, ReminderAlarms.CHANNEL_ID)
    } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    val packageUri = Uri.parse("package:$packageName")
    return buildList {
        add(DeliveryOption(getString(R.string.delivery), status, problem,
            notifications.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)))
        if (Build.VERSION.SDK_INT >= 31) {
            val allowed = alarms.hasExactAccess()
            add(DeliveryOption(getString(R.string.exact), if (allowed) getString(R.string.granted) else getString(R.string.denied),
                getString(R.string.exact_lower).takeUnless { allowed }, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val allowed = manager.canUseFullScreenIntent()
            add(DeliveryOption(getString(R.string.full_screen), if (allowed) getString(R.string.granted) else getString(R.string.denied),
                getString(R.string.full_lower).takeUnless { allowed },
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri)))
        }
    }
}

internal fun Activity.missingDelivery() = deliveryOptions().mapNotNull { it.problem }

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
            message(getString(R.string.setting_missing))
        }
    }
}
