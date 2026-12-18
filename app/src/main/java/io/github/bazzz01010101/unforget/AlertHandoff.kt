package io.github.bazzz01010101.unforget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/** The receiver's CPU wake lock need not last until Android starts the service. */
internal object AlertHandoff {
    private const val TIMEOUT_MS = 10_000L
    private val main = Handler(Looper.getMainLooper())
    private val pending = mutableMapOf<Pair<Int, Long>, PowerManager.WakeLock>()

    // Both endpoints run in the same process. One start must not release another alarm's lock.
    @Synchronized fun begin(context: Context, id: Int, revision: Long) {
        val key = id to revision
        if (key in pending) return
        val lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Unforget:AlertHandoff")
        lock.setReferenceCounted(false)
        lock.acquire(TIMEOUT_MS)
        pending[key] = lock
        val app = context.applicationContext
        main.postDelayed({
            if (finish(app, id, revision)) DeliveryLog.record(app, "HANDOFF_TIMEOUT", id, revision)
        }, TIMEOUT_MS)
    }

    @Synchronized fun finish(context: Context, id: Int, revision: Long): Boolean {
        val lock = pending.remove(id to revision) ?: return false
        context.tryAlert("WAKE_RELEASE_FAILED", id, revision) { if (lock.isHeld) lock.release() }
        return true
    }
}

/** A failing platform operation should not prevent independent alert channels from running. */
internal inline fun <T> Context.tryAlert(stage: String, id: Int, revision: Long = 0, block: () -> T): T? =
    try {
        block()
    } catch (e: RuntimeException) {
        DeliveryLog.record(this, stage, id, revision, e)
        null
    }
