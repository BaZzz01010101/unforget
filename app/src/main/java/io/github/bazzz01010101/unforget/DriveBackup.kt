package io.github.bazzz01010101.unforget

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

internal class DriveBackup(context: Context) {
    private val app = context.applicationContext
    val prefs = app.getSharedPreferences("drive_local", Context.MODE_PRIVATE)
    val enabled get() = prefs.contains("owner")
    private val jobs get() = app.getSystemService(JobScheduler::class.java)

    fun status(context: Context): String {
        val last = prefs.getLong("last", 0)
        return when {
            !enabled -> context.getString(R.string.drive_off)
            prefs.getBoolean("reconnect", false) -> context.getString(R.string.drive_reconnect)
            prefs.getBoolean("failed", false) -> context.getString(R.string.drive_retry)
            prefs.contains("pending") -> context.getString(R.string.drive_pending)
            else -> context.getString(R.string.drive_last, context.formats.dateTime(last))
        }
    }

    fun enable(owner: String) {
        val edit = prefs.edit()
        if (owner != prefs.getString("owner", null)) edit.remove("last")
        edit.putString("owner", owner).remove("failed").remove("reconnect").apply()
        changed(true)
    }

    fun disable() {
        prefs.edit().remove("owner").remove("pending").remove("last").apply()
        jobs.cancel(JOB_ID)
    }

    fun changed(immediate: Boolean = false) {
        if (!enabled) return
        prefs.edit().putString("pending", UUID.randomUUID().toString()).apply()
        if (prefs.getBoolean("reconnect", false)) return
        schedule(immediate)
    }

    fun schedule(immediate: Boolean = false) {
        if (!enabled || !prefs.contains("pending") || prefs.getBoolean("reconnect", false)) return
        runCatching {
            if (!immediate && jobs.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(app, DriveJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setMinimumLatency(if (immediate) 0L else 60_000L)
                .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
            check(jobs.schedule(job) == JobScheduler.RESULT_SUCCESS)
        }.onFailure { prefs.edit().putBoolean("failed", true).apply() }
    }

    // Capture the account and change ID on the main thread. A change during an upload
    // must keep its own pending job, even if the previous upload succeeded.
    data class Pending(val owner: String, val generation: String)
    enum class Result { SAVED, RECONNECT, RETRY }

    fun pending(): Pending? {
        val owner = prefs.getString("owner", null) ?: return null
        val generation = prefs.getString("pending", null) ?: return null
        return Pending(owner, generation)
    }

    fun upload(pending: Pending): Result {
        try {
            val source = prefs.getString("source", null) ?: UUID.randomUUID().toString().also {
                check(prefs.edit().putString("source", it).commit())
            }
            val auth = Tasks.await(Identity.getAuthorizationClient(app).authorize(request()), 45, TimeUnit.SECONDS)
            val token = auth.accessToken
            if (auth.hasResolution() || token == null) return Result.RECONNECT
            val drive = DriveFiles(DriveHttp(token))
            if (drive.owner() != pending.owner) return Result.RECONNECT
            if (pending() != pending || Thread.currentThread().isInterrupted) return Result.RETRY
            drive.save(ReminderStore(app).snapshot(), source)
            return Result.SAVED
        } catch (e: Exception) {
            return if (e is SecurityException || e is DriveHttpError && e.status == 401) Result.RECONNECT else Result.RETRY
        }
    }

    fun complete(request: Pending, result: Result): Boolean {
        val current = pending() ?: return false
        if (current != request) return true
        val edit = prefs.edit()
        when (result) {
            Result.SAVED -> edit.putLong("last", System.currentTimeMillis()).remove("failed").remove("pending")
            Result.RECONNECT -> edit.putBoolean("reconnect", true)
            Result.RETRY -> edit.putBoolean("failed", true)
        }
        edit.apply()
        return result == Result.RETRY
    }

    companion object {
        private const val JOB_ID = 417
        val worker = Executors.newSingleThreadExecutor()
        fun request(): AuthorizationRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.appdata"))).build()
    }
}

class DriveJob : JobService() {
    private var serial = 0
    private var running: Future<*>? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val backup = DriveBackup(this)
        val pending = backup.pending() ?: return false
        val attempt = ++serial
        running = DriveBackup.worker.submit {
            val result = backup.upload(pending)
            mainExecutor.execute {
                if (attempt == serial) jobFinished(params, backup.complete(pending, result))
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        serial++
        running?.cancel(true)
        return DriveBackup(this).enabled
    }
}
