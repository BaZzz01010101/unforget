package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.FileProvider
import java.io.File
import java.lang.ref.WeakReference
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class DeliveryLogProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException()
        return super.openFile(uri, mode)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}

/** One private database, accessed only on the diagnostics worker. */
internal class DeliveryHistory(file: File) : AutoCloseable {
    private val db = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
        try {
            execSQL("CREATE TABLE IF NOT EXISTS log (seq INTEGER PRIMARY KEY, stamp INTEGER, line TEXT)")
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun prune(now: Long) {
        db.execSQL("DELETE FROM log WHERE stamp < ?",
            arrayOf(now - 30L * 86_400_000))
    }

    fun append(now: Long, line: String) {
        db.beginTransaction()
        try {
            prune(now)
            db.execSQL("INSERT INTO log(stamp, line) VALUES (?, ?)", arrayOf(now, line))
            db.execSQL("DELETE FROM log WHERE seq <= (SELECT MAX(seq) FROM log) - 5000")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun writeTo(out: Appendable, now: Long) {
        prune(now)
        db.rawQuery("SELECT line FROM log ORDER BY seq", null).use { rows ->
            while (rows.moveToNext()) out.append(rows.getString(0)).append('\n')
        }
    }

    override fun close() = db.close()
}

/** Only fixed stage names, local numeric IDs, times, flags and error classes belong here. */
internal object DeliveryLog {
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1024))
    private val main = Handler(Looper.getMainLooper())

    // Keep the receiver alive for queued writes without delaying service startup.
    fun finishAfterWrites(pending: BroadcastReceiver.PendingResult) {
        val done = AtomicBoolean()
        val finish = Runnable { if (done.compareAndSet(false, true)) pending.finish() }
        main.postDelayed(finish, 1500)
        runCatching {
            worker.execute {
                main.removeCallbacks(finish)
                finish.run()
            }
        }.onFailure { finish.run() }
    }

    private var database: DeliveryHistory? = null
    private var lastCleanup = 0L

    private fun history(app: Context): DeliveryHistory =
        database ?: DeliveryHistory(File(app.noBackupFilesDir, "delivery.db")).also { database = it }

    private fun cleanCache(app: Context, now: Long) {
        File(app.cacheDir, "shared-diagnostics").listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < now - 86_400_000L) file.delete()
        }
    }

    fun record(context: Context, stage: String, id: Int = 0, revision: Long = 0, error: Throwable? = null) {
        // Never block alarm delivery on a database write or log exception messages / URIs.
        runCatching {
            val app = context.applicationContext
            val now = System.currentTimeMillis()
            val elapsed = SystemClock.elapsedRealtime()
            val failure = error?.javaClass?.simpleName
            worker.execute {
                runCatching {
                    val line = buildString {
                        append(Instant.ofEpochMilli(now)).append(" elapsedMs=").append(elapsed)
                        append(" version=").append(BuildConfig.VERSION_NAME).append(" api=").append(Build.VERSION.SDK_INT)
                        if (id > 0) append(" id=").append(id)
                        if (revision > 0) append(" rev=").append(revision)
                        append(' ').append(stage)
                        if (failure != null) append(" error=").append(failure)
                    }
                    history(app).append(now, line)
                    if (now - lastCleanup >= 3_600_000L) {
                        cleanCache(app, now)
                        lastCleanup = now
                    }
                }
            }
        }
    }

    fun wake(context: Context, recovery: Boolean, receivedAt: Long) {
        val state = runCatching {
            val power = context.getSystemService(PowerManager::class.java)
            val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            "locked=$locked interactive=${power.isInteractive} idle=${power.isDeviceIdleMode} saver=${power.isPowerSaveMode}"
        }.getOrDefault("state=unknown")
        record(context, "RECEIVED atMs=$receivedAt recovery=$recovery $state")
    }

    internal fun attachment(context: Context, history: DeliveryHistory, now: Long): Intent {
        val folder = File(context.cacheDir, "shared-diagnostics").apply { mkdirs() }
        val file = File.createTempFile("Unforget-$now-", ".txt", folder)
        val uri = try {
            file.bufferedWriter(Charsets.UTF_8).use { out ->
                out.appendLine("Unforget ${BuildConfig.VERSION_NAME} | Android API ${Build.VERSION.SDK_INT} | UTC | exported ${Instant.ofEpochMilli(now)}")
                history.writeTo(out, now)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", file)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Unforget", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun prepare(app: Context, ready: (Result<Intent>) -> Unit) {
        runCatching {
            worker.execute {
                val result = runCatching {
                    val now = System.currentTimeMillis()
                    cleanCache(app, now)
                    Intent.createChooser(attachment(app, history(app), now), app.localized().getString(R.string.share_log))
                }
                main.post { ready(result) }
            }
        }.onFailure { ready(Result.failure(it)) }
    }

    fun share(activity: Activity) {
        val owner = WeakReference(activity)
        prepare(activity.applicationContext) { result ->
            val current = owner.get() ?: return@prepare
            if (current.isFinishing || current.isDestroyed) return@prepare
            runCatching { current.startActivity(result.getOrThrow()) }
                .onFailure { current.message(current.getString(R.string.log_share_failed)) }
        }
    }
}
