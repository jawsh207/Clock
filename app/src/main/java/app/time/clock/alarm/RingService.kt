package app.time.clock.alarm

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import app.time.clock.data.Settings

private const val TAG = "Ring"

/**
 * Rings an alarm or a finished timer: it plays the sound, buzzes, and keeps the note up until the
 * ring ends. The sound comes from here and not from the note, because Android stops a note's own
 * sound the moment the shade opens, and a ringing alarm must not stop then.
 */
class RingService : Service() {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())

    /** Stops the sound at the end of the "Silence after" time. The note stays. */
    private val silence = Runnable { stopSound() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) begin(intent)
        return START_NOT_STICKY
    }

    /** Starts one ring, and takes over from an older one. */
    private fun begin(intent: Intent) {
        val ring = intent.getParcelableExtra(EXTRA_RING, Intent::class.java) ?: return end()
        if (Alarms.fromIntent(ring) == null && Timers.ringingTimer(ring) == null) return end()
        val fullScreen = intent.getBooleanExtra(EXTRA_FULL_SCREEN, true)
        // The app may have been closed since the alarm was set, so its channels are made here.
        Notifications.createChannels(this)
        val note = RingAlert.build(this, ring, fullScreen) ?: return end()
        stopSound()
        // The note must be up within a few seconds of the start, so it goes first.
        startForeground(ALERT_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        holdAwake(intent.getIntExtra(EXTRA_SILENCE, 0))
        startSound(ring)
        if (fullScreen) openScreen(ring)
        val minutes = intent.getIntExtra(EXTRA_SILENCE, 0)
        if (minutes > 0) main.postDelayed(silence, minutes * 60_000L)
    }

    /**
     * Asks for the ring screen. The phone may refuse to bring a screen up from the background,
     * and then the note is the whole ring. This is a request, never a requirement.
     */
    private fun openScreen(ring: Intent) {
        runCatching { ringScreenIntent(this, ringScreen(this, ring)).send() }
            .onFailure { Log.w(TAG, "Could not open the ring screen", it) }
    }

    /** The alarm's own sound, playing in a loop, else the phone's default alarm sound. */
    private fun startSound(ring: Intent) {
        val sound = runCatching {
            val chosen = Alarms.fromIntent(ring)?.sound?.takeIf(String::isNotBlank)?.let(Uri::parse)
            val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val playing = chosen?.let { RingtoneManager.getRingtone(this, it) }
                ?: RingtoneManager.getRingtone(this, default)
            playing?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                isLooping = true
                volume = 1f
                play()
            }
        }.onFailure { Log.w(TAG, "Could not play the sound", it) }.getOrNull()
        ringtone = sound
        // An alarm says whether it buzzes; a timer always does.
        if (sound == null || Alarms.fromIntent(ring)?.vibrate != false) vibrate()
    }

    private fun vibrate() {
        vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator?.also { device ->
            runCatching { device.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 800), 0)) }
        }
    }

    /** Keeps the phone awake while the ring runs, so the sound and the timer are not cut. */
    private fun holdAwake(minutes: Int) {
        val manager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = runCatching {
            manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Clock:ring").apply {
                setReferenceCounted(false)
                acquire((minutes.coerceAtLeast(1) + 1) * 60_000L)
            }
        }.onFailure { Log.w(TAG, "Could not hold the phone awake", it) }.getOrNull()
    }

    /** Stops the sound and the buzz. The note and the screen stay. */
    private fun stopSound() {
        main.removeCallbacks(silence)
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
        ringtone = null
        vibrator = null
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    /** Ends the ring for good: the sound goes and the note with it. */
    private fun end() {
        stopSelf()
    }

    override fun onDestroy() {
        stopSound()
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { RingAlert.remove(this) }
        super.onDestroy()
    }

    companion object {

        private const val ACTION_START = "app.time.clock.action.RING_START"
        private const val EXTRA_RING = "app.time.clock.extra.RING"
        private const val EXTRA_SILENCE = "app.time.clock.extra.SILENCE"
        private const val EXTRA_FULL_SCREEN = "app.time.clock.extra.FULL_SCREEN"

        /** Starts a ring: the sound, the buzz, the note, and the ring screen when the phone allows it. */
        fun start(context: Context, ring: Intent, settings: Settings) {
            val intent = Intent(context, RingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RING, ring)
                .putExtra(EXTRA_SILENCE, settings.silenceAfterMinutes)
                .putExtra(EXTRA_FULL_SCREEN, settings.fullScreenAlerts)
            // An exact alarm may start a foreground service from the background.
            runCatching { context.startForegroundService(intent) }
                .onFailure { Log.w(TAG, "Could not start the ring", it) }
        }

        /**
         * Ends a running ring: the sound stops and the note goes. Stopping a service is allowed
         * from the background, so this works from the screen and from the note's buttons alike.
         */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, RingService::class.java)) }
        }
    }
}
