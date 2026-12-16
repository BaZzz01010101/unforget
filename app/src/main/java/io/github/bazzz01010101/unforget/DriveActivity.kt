package io.github.bazzz01010101.unforget

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity

class DriveActivity : LocalizedActivity() {
    private val backup by lazy { DriveBackup(this) }
    private val client by lazy { Identity.getAuthorizationClient(this) }
    private lateinit var status: TextView
    private var restoring = false
    private var busy = false
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (!busy) status.text = backup.status(this)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        restoring = state?.getBoolean("restore") ?: false
        draw()
    }

    override fun onStart() {
        super.onStart()
        backup.prefs.registerOnSharedPreferenceChangeListener(changed)
        if (!busy) status.text = backup.status(this)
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
        val state = if (busy) getString(R.string.drive_working) else backup.status(this)
        status = label(state, SIZE_BODY, INK, medium = true)
        val content = column().apply {
            setPadding(dp(12), dp(14), dp(12), dp(24))
            fill(label(getString(R.string.backup_intro), SIZE_BODY, MUTED).apply {
                setPadding(dp(4), 0, dp(4), 0)
            })
            gap(12)
            fill(settingsCard(R.string.drive) {
                if (backup.enabled) {
                    fill(switchLine(getString(R.string.drive_auto), true) {
                        if (!busy) backup.disable()
                        draw()
                    })
                    addDivider(inset = 16)
                }
                fill(column().apply {
                    setPadding(dp(16), dp(12), dp(16), 0)
                    fill(status)
                    gap(6)
                    fill(label(getString(R.string.drive_short), SIZE_BODY, MUTED))
                    gap(12)
                    val action = if (!backup.enabled) R.string.drive_enable
                        else if (backup.prefs.getBoolean("reconnect", false)) R.string.drive_reconnect else R.string.drive_now
                    fill(AdaptiveRow(this@DriveActivity, dp(8)).apply {
                        addView(button(getString(action), ButtonStyle.FILLED) { authorize(false) })
                        addView(button(getString(R.string.restore_copy)) { authorize(true) })
                    })
                    disclosure(R.string.drive_info)
                })
            })
            gap(12)
            fill(settingsCard(R.string.android_backup) {
                val last = BackupStatus(this@DriveActivity).lastBackupAt
                fill(column().apply {
                    setPadding(dp(16), dp(12), dp(16), 0)
                    fill(label(if (last == 0L) getString(R.string.no_backup)
                        else getString(R.string.last_backup, formats.dateTime(last)), SIZE_BODY, INK, medium = true))
                    gap(6)
                    fill(label(getString(R.string.android_short), SIZE_BODY, MUTED))
                    disclosure(R.string.android_info)
                })
            })
        }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar(getString(R.string.backup), iconButton(R.drawable.ic_back, getString(R.string.back)) { finish() }))
            addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    private fun LinearLayout.disclosure(info: Int) {
        val details = label(getString(info), SIZE_BODY, MUTED).apply {
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        fill(details)
        val toggle = button(getString(R.string.backup_more), ButtonStyle.TEXT) {}
        toggle.setPadding(0, 0, dp(12), 0)
        toggle.setOnClickListener {
            val expand = details.visibility == View.GONE
            details.visibility = if (expand) View.VISIBLE else View.GONE
            toggle.setText(if (expand) R.string.backup_less else R.string.backup_more)
        }
        addView(toggle, LinearLayout.LayoutParams(-2, -2))
    }

    private fun authorize(restore: Boolean) {
        if (busy) return
        busy = true
        restoring = restore
        status.text = getString(R.string.drive_working)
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
                else showCopies(copies) { copy ->
                    load({ files.restore(copy) }) { snapshot ->
                        AlertDialog.Builder(this).setTitle(R.string.restore_question)
                            .setMessage(getString(R.string.replace_data,
                                getString(R.string.drive_contents, formats.dateTime(copy.created), snapshot.events.size)))
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.replace) { _, _ ->
                                ReminderAlarms(this).restoreBackup(snapshot)
                                message(getString(R.string.imported))
                            }.show()
                    }
                }
            }
        } else load({ files.owner() }) { owner ->
            backup.enable(owner)
            draw()
        }
    }

    internal fun showCopies(copies: List<DriveCopy>, select: (DriveCopy) -> Unit) {
        val rows = column()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.drive_restore)
            .setView(scroll(rows)).setNegativeButton(R.string.cancel, null).create()
        copies.forEachIndexed { index, copy ->
            if (index > 0) rows.addDivider(inset = 20)
            val date = formats.dateTime(copy.created)
            rows.fill(column().apply {
                setPadding(dp(20), dp(12), dp(20), dp(12))
                if (index == 0) fill(label(getString(R.string.latest_copy), SIZE_SMALL, ACCENT, medium = true))
                fill(label(date, SIZE_LARGE, INK, medium = true))
                copy.count?.let { fill(label(getString(R.string.copy_count, it), SIZE_BODY, MUTED)) }
                gap(8)
                fill(button(getString(R.string.restore_copy), ButtonStyle.OUTLINED) {
                    dialog.dismiss()
                    select(copy)
                }.apply { contentDescription = getString(R.string.restore_item, date) })
            })
        }
        dialog.show()
    }

    private fun <T> load(work: () -> T, done: (T) -> Unit) {
        busy = true
        status.text = getString(R.string.drive_working)
        DriveBackup.worker.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    busy = false
                    status.text = backup.status(this)
                    result.fold(done) { failed() }
                }
            }
        }
    }

    private fun failed() {
        if (isFinishing || isDestroyed) return
        busy = false
        status.text = getString(R.string.drive_error)
        message(getString(R.string.drive_error))
    }

    private companion object { const val AUTH = 51 }
}
