package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/**
 * Export and import: all events, lists and retention periods in a JSON file the user picks.
 * The activity hands over its results and instance state, so an import waiting for confirmation survives rotation.
 */
internal class FileTransfer(private val activity: Activity, private val imported: () -> Unit) {
    private var pendingImport: Uri? = null

    fun export() = pick(create = true)

    fun import() = pick(create = false)

    fun save(state: Bundle) {
        state.putString(PENDING, pendingImport?.toString())
    }

    fun restore(state: Bundle?) {
        state?.getString(PENDING)?.let { read(Uri.parse(it)) }
    }

    /** Handles the file picker's answer; false for results that are not about files. */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != EXPORT && requestCode != IMPORT) return false
        val uri = data?.data
        if (resultCode == Activity.RESULT_OK && uri != null) {
            if (requestCode == EXPORT) write(uri) else read(uri)
        }
        return true
    }

    private fun pick(create: Boolean) {
        val action = if (create) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT
        val picker = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
        if (create) picker.putExtra(Intent.EXTRA_TITLE, "Unforget-${LocalDate.now()}.json")
        try {
            activity.startActivityForResult(picker, if (create) EXPORT else IMPORT)
        } catch (_: ActivityNotFoundException) {
            activity.message(activity.getString(R.string.no_picker))
        }
    }

    private fun write(uri: Uri) {
        val snapshot = ReminderStore(activity).snapshot()
        val app = activity.applicationContext
        Thread {
            val result = runCatching {
                val bytes = snapshot.encode().toByteArray(Charsets.UTF_8)
                require(bytes.size <= MAX_BYTES)
                requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }
            activity.runOnUiThread { app.message(if (result.isSuccess) activity.getString(R.string.exported) else activity.getString(R.string.write_failed)) }
        }.start()
    }

    private fun read(uri: Uri) {
        pendingImport = uri
        val resolver = activity.contentResolver
        Thread {
            val parsed = runCatching {
                requireNotNull(resolver.openInputStream(uri)).use { input ->
                    val buffer = ByteArray(8192)
                    val output = ByteArrayOutputStream()
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= MAX_BYTES)
                        output.write(buffer, 0, count)
                    }
                    EventBackup.decode(output.toString("UTF-8"))
                }
            }
            activity.runOnUiThread { confirm(uri, parsed.getOrNull()) }
        }.start()
    }

    private fun confirm(uri: Uri, backup: EventBackup?) {
        if (activity.isDestroyed || activity.isFinishing || uri != pendingImport) return
        if (backup == null) {
            pendingImport = null
            activity.message(activity.getString(R.string.read_failed))
            return
        }
        val counts = EventList.entries.joinToString("\n") { list -> "${activity.getString(list.label)}: ${backup.events.count { it.list == list }}" }
        AlertDialog.Builder(activity).setTitle(activity.getString(R.string.confirm_import))
            .setMessage(activity.getString(R.string.replace_data, counts))
            .setNegativeButton(activity.getString(R.string.cancel)) { _, _ -> pendingImport = null }
            .setOnCancelListener { pendingImport = null }
            .setPositiveButton(activity.getString(R.string.import_file)) { _, _ ->
                pendingImport = null
                ReminderAlarms(activity).restoreBackup(backup)
                imported()
                activity.message(activity.getString(R.string.imported))
            }.show()
    }

    private companion object {
        const val EXPORT = 2
        const val IMPORT = 3
        const val MAX_BYTES = 16 * 1024 * 1024
        const val PENDING = "pendingImport"
    }
}
