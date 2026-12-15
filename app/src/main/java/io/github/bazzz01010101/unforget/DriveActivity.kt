package io.github.bazzz01010101.unforget

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.LinearLayout
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity

class DriveActivity : LocalizedActivity() {
    private val backup by lazy { DriveBackup(this) }
    private val client by lazy { Identity.getAuthorizationClient(this) }
    private lateinit var status: ListLine
    private var restoring = false
    private var busy = false
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (!busy) status.value = backup.status(this)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        restoring = state?.getBoolean("restore") ?: false
        draw()
    }

    override fun onStart() {
        super.onStart()
        backup.prefs.registerOnSharedPreferenceChangeListener(changed)
        if (!busy) status.value = backup.status(this)
    }

    override fun onStop() {
        backup.prefs.unregisterOnSharedPreferenceChangeListener(changed)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("restore", restoring)
        super.onSaveInstanceState(outState)
    }

    private fun draw() {
        status = line(getString(R.string.drive_auto), backup.status(this))
        val content = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(24))
            fill(group { fill(status.view) })
            gap(16)
            fill(label(getString(R.string.drive_info), SIZE_BODY, MUTED))
            gap(16)
            val action = if (!backup.enabled) R.string.drive_enable
                else if (backup.prefs.getBoolean("reconnect", false)) R.string.drive_reconnect else R.string.drive_now
            fill(button(getString(action), ButtonStyle.FILLED) { authorize(false) })
            gap(8)
            fill(button(getString(R.string.drive_restore)) { authorize(true) })
            if (backup.enabled) {
                gap(8)
                fill(button(getString(R.string.drive_disable)) {
                    if (!busy) {
                        backup.disable()
                        draw()
                    }
                })
            }
            val last = BackupStatus(this@DriveActivity).lastBackupAt
            gap(20)
            fill(group {
                fill(line(getString(R.string.android_backup), if (last == 0L) getString(R.string.no_backup)
                    else getString(R.string.last_backup, formats.dateTime(last))).view)
            })
        }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar(getString(R.string.drive), iconButton(R.drawable.ic_back, getString(R.string.back)) { finish() }))
            addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    private fun authorize(restore: Boolean) {
        if (busy) return
        busy = true
        restoring = restore
        status.value = getString(R.string.drive_working)
        client.authorize(DriveBackup.request()).addOnSuccessListener { result ->
            if (!isDestroyed && !isFinishing) runCatching {
                val resolution = result.pendingIntent
                if (resolution == null) authorized(result)
                else startIntentSenderForResult(resolution.intentSender, AUTH, null, 0, 0, 0)
            }.onFailure { failed() }
        }.addOnFailureListener { failed() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != AUTH) return
        if (resultCode != RESULT_OK) {
            busy = false
            draw()
        } else runCatching { authorized(client.getAuthorizationResultFromIntent(data)) }.onFailure { failed() }
    }

    private fun authorized(result: AuthorizationResult) {
        val files = DriveFiles(DriveHttp(requireNotNull(result.accessToken)))
        if (restoring) {
            load({ files.list() }) { copies ->
                if (copies.isEmpty()) message(getString(R.string.drive_empty))
                else AlertDialog.Builder(this).setTitle(R.string.drive_restore)
                    .setItems(copies.map { formats.dateTime(it.created) }.toTypedArray()) { _, index ->
                        val copy = copies[index]
                        load({ files.restore(copy) }) { snapshot ->
                            AlertDialog.Builder(this).setTitle(R.string.confirm_import)
                                .setMessage(getString(R.string.replace_data,
                                    getString(R.string.drive_contents, formats.dateTime(copy.created), snapshot.events.size)))
                                .setNegativeButton(R.string.cancel, null)
                                .setPositiveButton(R.string.replace) { _, _ ->
                                    ReminderAlarms(this).restoreBackup(snapshot)
                                    message(getString(R.string.imported))
                                }.show()
                        }
                    }.show()
            }
        } else load({ files.owner() }) { owner ->
            backup.enable(owner)
            draw()
        }
    }

    private fun <T> load(work: () -> T, done: (T) -> Unit) {
        busy = true
        status.value = getString(R.string.drive_working)
        DriveBackup.worker.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    busy = false
                    status.value = backup.status(this)
                    result.fold(done) { failed() }
                }
            }
        }
    }

    private fun failed() {
        if (isFinishing || isDestroyed) return
        busy = false
        status.value = getString(R.string.drive_error)
        message(getString(R.string.drive_error))
    }

    private companion object { const val AUTH = 51 }
}
