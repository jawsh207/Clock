package app.time.clock.alarm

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
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import app.time.clock.R
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private const val TAG = "Ring"

/** With crescendo on, the sound grows from quiet to full over this time. */
private const val CRESCENDO_MS = 30_000L

/** How often the growing sound is turned up. */
private const val CRESCENDO_STEP_MS = 500L

/** The quietest that a growing sound starts. */
private const val CRESCENDO_START = 0.06f

/**
 * Rings an alarm or a finished timer: it plays the sound, buzzes, and keeps the note up until the
 * ring ends. The sound comes from here and not from the note, because Android stops a note's own
 * sound the moment the shade opens, and a ringing alarm must not stop then.
 */
class RingService : Service() {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null

    /** The ring that is on now, so its end can mark the alarm and change the note. */
    private var current: Intent? = null

    /** The saved "Silence after" time of the ring that is on now. */
    private var silenceMinutes = 0

    /** When the growing sound started, on the phone's own clock. */
    private var crescendoStarted = 0L

    private val main = Handler(Looper.getMainLooper())

    /** The sound plays here, off the main thread, as in the system's clock app. */
    private lateinit var player: HandlerThread
    private lateinit var sound: Handler

    /** Each start and each stop takes a number, so a late start never plays after a stop. */
    @Volatile
    private var generation = 0

    private val audio: AudioManager? get() = getSystemService(AudioManager::class.java)

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Turns the growing sound up by one step. It runs on the sound thread. */
    private val grow = object : Runnable {
        override fun run() {
            val playing = ringtone ?: return
            val played = SystemClock.elapsedRealtime() - crescendoStarted
            val level = CRESCENDO_START + (1f - CRESCENDO_START) * (played.toFloat() / CRESCENDO_MS)
            runCatching { playing.volume = level.coerceIn(CRESCENDO_START, 1f) }
            if (played < CRESCENDO_MS) sound.postDelayed(this, CRESCENDO_STEP_MS)
        }
    }

    /** Stops the sound at the end of the "Silence after" time, and leaves the ring as missed. */
    private val silence = Runnable { afterSilence() }

    override fun onCreate() {
        super.onCreate()
        player = HandlerThread("ringtone-player").apply { start() }
        sound = Handler(player.looper)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = intent ?: return START_NOT_STICKY
        when (request.action) {
            // The system's own alarm ends here: no receiver sits between it and the sound.
            ACTION_RING -> {
                // A repeating alarm goes back for its next day at once, so nothing later can lose it.
                Alarms.fromIntent(request)?.let { Alarms.keepNext(this, it) }
                val saved = settings()
                begin(request, saved.silenceAfterMinutes, saved.crescendo)
            }

            // An alarm or timer set by an older version rings through the receiver.
            ACTION_START -> {
                val ring = request.getParcelableExtra(EXTRA_RING, Intent::class.java)
                if (ring == null) {
                    endBeforeRing()
                } else {
                    begin(
                        ring,
                        request.getIntExtra(EXTRA_SILENCE, 0),
                        request.getBooleanExtra(EXTRA_CRESCENDO, true),
                    )
                }
            }

            // The app ends one ring, such as a finished timer dismissed from its card. Another
            // ring that is on must keep sounding, so only the named one stops.
            ACTION_STOP -> {
                val on = current
                when {
                    on == null -> stopSelf()
                    on.data == request.data -> end()
                }
            }

            // A service that is started without a ring is stopped at once, so it never waits
            // for a note that will not come.
            else -> if (current == null) endBeforeRing()
        }
        return START_NOT_STICKY
    }

    /**
     * Stops a start that brings no ring. The service was started as a foreground service, and
     * Android ends the whole app if such a service stops before it goes to the foreground, so it
     * goes there for a moment with a quiet note first. A ring that is already on is left alone.
     */
    private fun endBeforeRing() {
        if (current != null) return
        runCatching {
            Notifications.createChannels(this)
            val note = NotificationCompat.Builder(this, Notifications.CHANNEL_RING)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setSilent(true)
                .build()
            startForeground(ALERT_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }.onFailure { Log.w(TAG, "Could not stop the empty start cleanly", it) }
        end()
    }

    /** The saved settings, or the defaults when they cannot be read in time. */
    private fun settings(): Settings = runCatching {
        runBlocking { withTimeout(1_000L) { SettingsStore.get(this@RingService).settings.first() } }
    }.getOrDefault(Settings())

    /** Starts one ring, and takes over from an older one. */
    private fun begin(ring: Intent, silenceMinutes: Int, crescendoOn: Boolean) {
        if (Alarms.fromIntent(ring) == null && Timers.ringingTimer(ring) == null) return endBeforeRing()
        // The app may have been closed since the alarm was set, so its channels are made here.
        Notifications.createChannels(this)
        val note = RingAlert.build(this, ring) ?: return endBeforeRing()
        stopSound()
        current = ring
        ringing = ring
        this.silenceMinutes = silenceMinutes
        // The note must be up within a few seconds of the start, so it goes first.
        startForeground(ALERT_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        // A ringing timer's countdown note would go on below 0: the ring note takes its place.
        Timers.ringingTimer(ring)?.let { RunningNotes.hideTimer(this, it.id) }
        // The upcoming-alarm note has done its work once the alarm rings.
        Alarms.fromIntent(ring)?.let { Upcoming.hide(this, it.id) }
        holdAwake()
        takeFocus()
        startSound(ring, crescendoOn)
        if (silenceMinutes > 0) main.postDelayed(silence, silenceMinutes * 60_000L)
    }

    /**
     * Plays the alarm's own sound in a loop, or the timer sound from Settings for a timer, else
     * the phone's default alarm sound. A phone whose
     * alarm volume is 0 stays quiet, as in the system's clock app: the buzz and the screen still
     * say the alarm. With crescendo on, the sound starts quiet and grows.
     */
    private fun startSound(ring: Intent, crescendoOn: Boolean) {
        val alarm = Alarms.fromIntent(ring)
        // An alarm says whether it buzzes; a timer always does.
        if (alarm?.vibrate != false) vibrate()
        val level = audio?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 0
        if (level <= 0) return
        val chosen = if (alarm != null) {
            alarm.sound?.takeIf(String::isNotBlank)?.let(Uri::parse)
        } else {
            settings().timerSound?.takeIf(String::isNotBlank)?.let(Uri::parse)
        }
        val gen = ++generation
        sound.post {
            if (gen != generation) return@post
            val playing = ringtoneFor(chosen) ?: ringtoneFor(defaultAlarmUri()) ?: return@post
            val started = runCatching {
                playing.audioAttributes = attributes
                playing.isLooping = true
                playing.volume = if (crescendoOn) CRESCENDO_START else 1f
                playing.play()
            }.onFailure { Log.w(TAG, "Could not play the sound", it) }.isSuccess
            if (!started) return@post
            ringtone = playing
            if (crescendoOn) {
                crescendoStarted = SystemClock.elapsedRealtime()
                sound.postDelayed(grow, CRESCENDO_STEP_MS)
            }
        }
    }

    /** The sound at [uri], or null when the phone cannot play it. */
    private fun ringtoneFor(uri: Uri?): Ringtone? {
        if (uri == null) return null
        return runCatching { RingtoneManager.getRingtone(this, uri) }.getOrNull()
    }

    /** The phone's default alarm sound, else its default ringtone. */
    private fun defaultAlarmUri(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    private fun vibrate() {
        vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator?.also { device ->
            runCatching { device.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 800), 0)) }
        }
    }

    /**
     * Asks for the sound for a moment, so the phone lowers other apps. A lost focus changes
     * nothing: another app must never silence an alarm.
     */
    private fun takeFocus() {
        val manager = audio ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { }
            .build()
        runCatching { manager.requestAudioFocus(request) }
        focus = request
    }

    /** Gives the sound focus back. */
    private fun dropFocus() {
        val request = focus ?: return
        focus = null
        runCatching { audio?.abandonAudioFocusRequest(request) }
    }

    /**
     * Keeps the phone awake until the ring ends, so the sound is not cut. The lock goes when the
     * ring goes, and the system takes it back if the app is stopped.
     */
    private fun holdAwake() {
        val manager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = runCatching {
            manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Clock:ring").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure { Log.w(TAG, "Could not hold the phone awake", it) }.getOrNull()
    }

    /** Stops the sound, the buzz and the focus. The note and the screen stay. */
    private fun stopSound() {
        main.removeCallbacks(silence)
        // The number changes first, so a start that is still queued does not play.
        generation++
        sound.removeCallbacks(grow)
        sound.post {
            runCatching { ringtone?.stop() }
            ringtone = null
        }
        runCatching { vibrator?.cancel() }
        vibrator = null
        dropFocus()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    /**
     * The "Silence after" time is over. The sound stops, and an alarm that was never dismissed is
     * kept as missed, with a note that still offers Dismiss. The ring itself is over, so the
     * service ends: nothing stays in the foreground once there is nothing to play.
     */
    private fun afterSilence() {
        val ring = current ?: return end()
        stopSound()
        // The ring is over, so its screen must not stay on for the rest of the night.
        closeScreen(ring)
        val alarm = Alarms.fromIntent(ring)
        if (alarm == null) return end()
        Alarms.noteMissed(this, alarm)
        RingAlert.showSilenced(this, ring, silenceMinutes)
        end()
    }

    /**
     * Tells the ring screen of [ring] to close. The address in the message is the ring's own, so a
     * newer ring keeps its screen.
     */
    private fun closeScreen(ring: Intent) {
        val intent = Intent(RingAlert.ACTION_SILENCED).setData(ring.data).setPackage(packageName)
        runCatching { sendBroadcast(intent) }
    }

    /** Ends the ring for good: the sound goes and the note with it. */
    private fun end() {
        stopSelf()
    }

    override fun onDestroy() {
        ringing = null
        current?.let(::closeScreen)
        stopSound()
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { RingAlert.remove(this) }
        // The queued stop still plays before the thread ends.
        player.quitSafely()
        super.onDestroy()
    }

    companion object {

        /**
         * The ring that sounds now, or null. Requests from other apps, such as "dismiss the
         * alarm", act on it. The service runs in the app's own process, so this is always current.
         */
        @Volatile
        var ringing: Intent? = null
            private set

        /** The system's own alarm. It carries the alarm or the timer, like a ring intent. */
        internal const val ACTION_RING = "app.time.clock.action.RING"

        private const val ACTION_START = "app.time.clock.action.RING_START"
        private const val ACTION_STOP = "app.time.clock.action.RING_STOP"
        private const val EXTRA_RING = "app.time.clock.extra.RING"
        private const val EXTRA_SILENCE = "app.time.clock.extra.SILENCE"
        private const val EXTRA_CRESCENDO = "app.time.clock.extra.CRESCENDO"

        /** Starts a ring: the sound, the buzz, and the note that asks for the ring screen. */
        fun start(context: Context, ring: Intent, settings: Settings) {
            val intent = Intent(context, RingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RING, ring)
                .putExtra(EXTRA_SILENCE, settings.silenceAfterMinutes)
                .putExtra(EXTRA_CRESCENDO, settings.crescendo)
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

        /**
         * Ends the ring at [address] only, if it is the one sounding now; any other ring goes on.
         * It is called from the app's own screen, which may start a plain service.
         */
        fun stopRing(context: Context, address: Uri) {
            val intent = Intent(context, RingService::class.java).setAction(ACTION_STOP).setData(address)
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "Could not stop the ring", it) }
        }
    }
}
