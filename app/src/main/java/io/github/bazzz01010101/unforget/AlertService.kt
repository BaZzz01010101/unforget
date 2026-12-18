package io.github.bazzz01010101.unforget

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Plays a fired reminder's sound and vibration in the app instead of through its notification channel.
 * The channel's sound, vibration and importance belong to the user's Android settings: turning them off
 * and on again can leave a channel muted without any visible sign, and the reminder would pass silently.
 * Every call happens on the main thread.
 */
internal object Ringer {
    private const val LONGEST_SOUND_MS = 60_000L
    private val VIBRATION = longArrayOf(0, 600, 400, 600, 400, 600)
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var audio: AudioManager? = null
    private var focus: AudioFocusRequest? = null
    private var onDone: (() -> Unit)? = null
    private var deadline = 0L
    private var reportPlayback: ((Boolean) -> Unit)? = null

    /** The reminder that is ringing now, or 0. */
    var ringing = 0
        private set

    private var vibrationEnd = 0L
    private val watch = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val playing = ringtone?.isPlaying == true
            reportPlayback?.invoke(playing)
            reportPlayback = null
            val active = playing || now < vibrationEnd
            if (active && now < deadline) handler.postDelayed(this, 500) else stop()
        }
    }

    /** Rings once for [id], replacing any signal that is still playing. Returns false when sound and vibration are off. */
    fun start(context: Context, id: Int, onDone: () -> Unit = {}): Boolean {
        release()
        val preferences = Preferences(context)
        val now = SystemClock.elapsedRealtime()
        try {
            if (preferences.vibration) {
                vibrate(context)
                DeliveryLog.record(context, "VIBRATION requested=${vibrator != null}", id)
            }
            if (preferences.sound) play(context, preferences.ringtone?.let(Uri::parse), id)
        } catch (e: RuntimeException) {
            DeliveryLog.record(context, "RINGER_FAILED", id, error = e)
            throw e
        }
        if (ringtone != null) reportPlayback = { playing ->
            DeliveryLog.record(context, "PLAYBACK_SAMPLE playing=$playing", id)
        }
        if (ringtone == null && vibrator == null) return false
        ringing = id
        this.onDone = onDone
        vibrationEnd = if (vibrator != null) now + VIBRATION.sum() else 0
        deadline = now + LONGEST_SOUND_MS
        // A melody the app can't read itself plays through the system, which can take a moment to start.
        handler.postDelayed(watch, 1_500)
        return true
    }

    /** Silences the signal: [id] limits this to one reminder, 0 silences whatever rings. */
    fun stop(id: Int = 0) {
        if (ringing == 0 || (id != 0 && id != ringing)) return
        val done = onDone
        release()
        done?.invoke()
    }

    private fun release() {
        handler.removeCallbacks(watch)
        reportPlayback = null
        ringtone?.stop()
        vibrator?.cancel()
        focus?.let { audio?.abandonAudioFocusRequest(it) }
        ringtone = null
        vibrator = null
        focus = null
        onDone = null
        ringing = 0
    }

    private fun play(context: Context, chosen: Uri?, id: Int) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        // A melody picked on another device, or since deleted, falls back to the system alarm sound.
        val sound = listOfNotNull(chosen, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)).firstNotNullOfOrNull {
            runCatching { RingtoneManager.getRingtone(context, it) }
                .onFailure { error -> DeliveryLog.record(context, "RINGTONE_LOAD_FAILED", id, error = error) }.getOrNull()
        } ?: run {
            DeliveryLog.record(context, "NO_RINGTONE", id)
            return
        }
        sound.audioAttributes = attributes
        sound.isLooping = false
        val manager = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes).build()
        val result = manager.requestAudioFocus(request)
        val volume = runCatching { manager.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull()
        DeliveryLog.record(context, "AUDIO_FOCUS result=$result alarmVolume=$volume", id)
        DeliveryLog.record(context, "PLAY_REQUEST", id)
        val failure = runCatching { sound.play() }.exceptionOrNull()
        if (failure != null) {
            DeliveryLog.record(context, "PLAY_FAILED", id, error = failure)
            manager.abandonAudioFocusRequest(request)
            return
        }
        DeliveryLog.record(context, "PLAY_RETURNED", id)
        ringtone = sound
        audio = manager
        focus = request
    }

    private fun vibrate(context: Context) {
        val device = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
            else context.getSystemService(Vibrator::class.java)
        if (!device.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(VIBRATION, -1)
        if (Build.VERSION.SDK_INT >= 33) {
            device.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION") // The VibrationAttributes overload needs API 33.
            device.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        vibrator = device
    }
}

/**
 * Keeps the app running in the foreground while [Ringer] plays a fired reminder, with the reminder's
 * notification as the service notification. When the signal ends, the notification stays.
 */
class AlertService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getIntExtra(EXTRA_ID, 0) ?: 0
        DeliveryLog.record(this, "SERVICE_ENTER", requested, intent?.getLongExtra(EXTRA_REVISION, 0) ?: 0)
        val store = ReminderStore(this)
        val reminder = store.find(requested)?.takeIf { it.fired }
        if (reminder == null) {
            DeliveryLog.record(this, "SERVICE_STALE", requested)
            // Answered between the alarm and this start. The service still has to enter the foreground once,
            // so it keeps the reminder that is still ringing, if any, or shows a placeholder for a moment.
            val ringing = store.find(Ringer.ringing)?.takeIf { Ringer.ringing != 0 }
            if (ringing != null) {
                enterForeground(ringing.id, ReminderAlarms(this).notice(ringing))
            } else {
                enterForeground(PLACEHOLDER_ID, Notification.Builder(this, ReminderAlarms.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification).build())
                finishSignal(STOP_FOREGROUND_REMOVE)
            }
            return START_NOT_STICKY
        }
        // A newer reminder takes over the service; the previous one keeps its notification.
        stopForeground(STOP_FOREGROUND_DETACH)
        try {
            val notice = ReminderAlarms(this).notice(reminder)
            enterForeground(reminder.id, notice)
            DeliveryLog.record(this, "FOREGROUND_RETURNED fullScreen=${notice.fullScreenIntent != null}",
                reminder.id, reminder.revision)
        } catch (e: RuntimeException) {
            DeliveryLog.record(this, "FOREGROUND_FAILED", reminder.id, reminder.revision, e)
            throw e
        }
        if (!Ringer.start(this, reminder.id) { finishSignal(afterSignal(reminder.id)) }) {
            finishSignal(afterSignal(reminder.id))
        }
        return START_NOT_STICKY
    }

    /**
     * An unanswered reminder keeps its notification. An answered one loses it here: while the notification
     * belongs to the service, Android ignores the app's own cancel().
     */
    private fun afterSignal(id: Int) =
        if (ReminderStore(this).find(id)?.fired == true) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE

    private fun enterForeground(id: Int, notice: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            // Apps that hold exact-alarm access may ring alarms from a system-exempted service.
            startForeground(id, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(id, notice)
        }
    }

    private fun finishSignal(notification: Int) {
        stopForeground(notification)
        stopSelf()
    }

    override fun onDestroy() {
        DeliveryLog.record(this, "SERVICE_DESTROY", Ringer.ringing)
        Ringer.stop()
        super.onDestroy()
    }

    companion object {
        private const val PLACEHOLDER_ID = Int.MAX_VALUE

        internal fun intent(context: Context, id: Int) = Intent(context, AlertService::class.java).putExtra(EXTRA_ID, id)
    }
}
