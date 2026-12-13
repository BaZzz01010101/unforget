package io.github.bazzz01010101.unforget

import android.annotation.SuppressLint
import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.os.ParcelFileDescriptor

/**
 * Android Auto Backup: about once a day, while the phone charges on Wi-Fi, Android copies the files listed in
 * res/xml/data_extraction_rules.xml to a hidden app folder in the user's Google Drive. Reinstalling the app on
 * the same Google account restores them. Even a size preflight calls onFullBackup before upload.
 */
class EventBackupAgent : BackupAgent() {
    // Unused: android:fullBackupOnly turns key/value backup off.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        super.onFullBackup(data)
        if (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER == 0) {
            BackupStatus(this).lastBackupAt = System.currentTimeMillis()
        }
    }

    override fun onRestoreFinished() {
        // Restored events have no alarms on this device yet, and the app may not be opened for a while.
        ReminderAlarms(this).restore(restored = true)
    }
}

/** Device-local backup state, kept out of the backup itself. */
internal class BackupStatus(context: Context) {
    private val data = context.getSharedPreferences("backup_state", Context.MODE_PRIVATE)

    /** Last backup attempt, including preflight. Android does not confirm upload here. */
    var lastBackupAt: Long
        get() = data.getLong("lastBackupAt", 0)
        @SuppressLint("ApplySharedPref") // Android may stop the backup process as soon as the agent returns.
        set(value) { data.edit().putLong("lastBackupAt", value).commit() }
}
