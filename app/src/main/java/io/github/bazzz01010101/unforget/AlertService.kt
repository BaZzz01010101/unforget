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
    private var owner: AlertService? = null
    private var app: Context? = null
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
            val playing = app?.tryAlert("PLAYBACK_CHECK_FAILED", ringing) { ringtone?.isPlaying } == true
            reportPlayback?.invoke(playing)
            reportPlayback = null
            val active = playing || now < vibrationEnd
            if (active && now < deadline) handler.postDelayed(this, 500) else stop()
        }
    }

    /** Rings once for [id], replacing any signal that is still playing. Returns false when sound and vibration are off. */
    fun start(context: Context, id: Int, service: AlertService? = null, onDone: () -> Unit = {}): Boolean {
        if (service !== owner) stop() else release()
        val preferences = Preferences(context)
        val now = SystemClock.elapsedRealtime()
        if (preferences.vibration) context.tryAlert("VIBRATION_FAILED", id) {
            vibrate(context)
            DeliveryLog.record(context, "VIBRATION requested=${vibrator != null}", id)
        }
        if (preferences.sound) context.tryAlert("SOUND_FAILED", id) {
            play(context, preferences.ringtone?.let(Uri::parse), id)
        }
        if (ringtone == null && vibrator == null) return false
        app = context.applicationContext
        owner = service
        if (ringtone != null) reportPlayback = { playing ->
            DeliveryLog.record(context, "PLAYBACK_SAMPLE playing=$playing", id)
        }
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

    fun ownedBy(service: AlertService) = owner === service

    fun releaseOwner(service: AlertService) {
        if (ownedBy(service)) release()
    }

    private fun release() {
        handler.removeCallbacks(watch)
        reportPlayback = null
        app?.tryAlert("SOUND_STOP_FAILED", ringing) { ringtone?.stop() }
        app?.tryAlert("VIBRATION_STOP_FAILED", ringing) { vibrator?.cancel() }
        app?.tryAlert("FOCUS_RELEASE_FAILED", ringing) { focus?.let { audio?.abandonAudioFocusRequest(it) } }
        app = null
        owner = null
        audio = null
        ringtone = null
        vibrator = null
        focus = null
        onDone = null
        ringing = 0
    }

    private fun play(context: Context, chosen: Uri?, id: Int) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val manager = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes).build()
        val result = context.tryAlert("FOCUS_FAILED", id) { manager.requestAudioFocus(request) }
        val volume = context.tryAlert("VOLUME_CHECK_FAILED", id) { manager.getStreamVolume(AudioManager.STREAM_ALARM) }
        DeliveryLog.record(context, "AUDIO_FOCUS result=$result alarmVolume=$volume", id)
        // A restored/deleted melody can fail either while resolving the URI or later, on play().
        val choices = listOfNotNull(chosen, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
        for (uri in choices.distinct()) {
            val sound = context.tryAlert("RINGTONE_LOAD_FAILED", id) { RingtoneManager.getRingtone(context, uri) } ?: continue
            val played = context.tryAlert("PLAY_FAILED", id) {
                sound.audioAttributes = attributes
                sound.isLooping = false
                DeliveryLog.record(context, "PLAY_REQUEST", id)
                sound.play()
            }
            if (played == null) {
                context.tryAlert("SOUND_STOP_FAILED", id) { sound.stop() }
                continue
            }
            DeliveryLog.record(context, "PLAY_RETURNED", id)
            ringtone = sound
            audio = manager
            focus = request
            return
        }
        context.tryAlert("FOCUS_RELEASE_FAILED", id) { manager.abandonAudioFocusRequest(request) }
        DeliveryLog.record(context, "NO_RINGTONE", id)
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

    private var latestStart = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        val id = intent?.getIntExtra(EXTRA_ID, 0) ?: 0
        val revision = intent?.getLongExtra(EXTRA_REVISION, 0) ?: 0
        DeliveryLog.record(this, "SERVICE_ENTER", id, revision)
        try {
            startSignal(id, revision, intent?.getBooleanExtra("grouped", false) == true)
        } finally {
            AlertHandoff.finish(this, id, revision)
        }
        return START_NOT_STICKY
    }

    private fun startSignal(id: Int, revision: Long, grouped: Boolean) {
        val reminder = ReminderStore(this).find(id).currentSignal(revision)
        if (reminder == null) {
            DeliveryLog.record(this, "SERVICE_STALE", id, revision)
            // An existing foreground signal needs neither a new notification nor another full-screen intent.
            if (Ringer.ownedBy(this)) return
            tryAlert("PLACEHOLDER_FAILED", id, revision) {
                ReminderAlarms(this).channel()
                enterForeground(PLACEHOLDER_ID, Notification.Builder(this, ReminderAlarms.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification).build())
            }
            finishSignal(STOP_FOREGROUND_REMOVE)
            return
        }
        val alarms = ReminderAlarms(this)
        // A newer reminder takes over the service. The previous one keeps its notification.
        stopForeground(STOP_FOREGROUND_DETACH)
        val promoted = tryAlert("FOREGROUND_FAILED", id, revision) {
            val notice = alarms.notice(reminder, grouped = grouped)
            enterForeground(id, notice)
            DeliveryLog.record(this, "FOREGROUND_RETURNED fullScreen=${notice.fullScreenIntent != null}", id, revision)
        }
        if (promoted == null) {
            // Android can reject the foreground type even after accepting startForegroundService().
            Ringer.releaseOwner(this)
            stopSelf(latestStart)
            alarms.deliverDirect(reminder, rings = true, grouped = grouped)
            return
        }
        if (!Ringer.start(this, id, this) { finishSignal(afterSignal(id)) }) {
            finishSignal(afterSignal(id))
        }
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
        stopSelf(latestStart)
    }

    override fun onDestroy() {
        DeliveryLog.record(this, "SERVICE_DESTROY", Ringer.ringing)
        Ringer.releaseOwner(this)
        super.onDestroy()
    }

    companion object {
        private const val PLACEHOLDER_ID = Int.MAX_VALUE

        internal fun intent(context: Context, id: Int) = Intent(context, AlertService::class.java).putExtra(EXTRA_ID, id)
    }
}
