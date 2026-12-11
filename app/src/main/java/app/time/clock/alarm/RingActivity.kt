package app.time.clock.alarm

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.data.Timer
import app.time.clock.ui.theme.ClockTheme
import app.time.clock.util.TimeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "Ring"

/**
 * Rings an alarm or a finished timer: over the lock screen, with the screen on, playing the alarm
 * sound in a loop. It goes quiet after the "Silence after" setting, but the screen stays until it
 * is dismissed.
 */
class RingActivity : ComponentActivity() {

    /** The alarm that rings, or null when a timer rings. */
    private var alarm by mutableStateOf<Alarm?>(null)

    /** The timer that has finished, or null when an alarm rings. */
    private var timer by mutableStateOf<Timer?>(null)

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var soundStopped = false
    private var ringJob: Job? = null

    /** The saved settings, and null until they are read. The screen shows the defaults until then. */
    private var settings by mutableStateOf<Settings?>(null)

    /** Work that must finish after the screen closes: saving the alarm, or setting the snooze. */
    private val afterClose = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alarm = Alarms.fromIntent(intent)
        timer = Timers.ringingTimer(intent)
        // The app may have been closed since the alarm was set, so its channels are made here.
        Notifications.createChannels(this)
        if (alarm == null && timer == null) return finish()
        // The screen rings from now on, so the fallback note must not.
        RingAlert.cancel(this)
        // Back must not leave the ring going with no way out, and must not drop it: it dismisses.
        onBackPressedDispatcher.addCallback(this) { dismiss() }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        timer?.let { Notifications.timerDone(this, it.id, it.label) }

        // Ringing waits for the saved settings, so its silence time is the user's. A screen that
        // closes before they are read cancels this, and the ring never starts.
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                SettingsStore.get(this@RingActivity).settings.first()
            }
            settings = saved
            startRinging(saved)
        }

        setContent {
            val shown = settings ?: Settings()
            ClockTheme {
                val ringing = alarm
                if (ringing != null) {
                    AlarmRingScreen(
                        alarm = ringing,
                        use24 = TimeText.use24Hour(this, shown.timeFormat),
                        snoozeMinutes = shown.snoozeMinutes,
                        onSnooze = ::snooze,
                        onDismiss = ::dismiss,
                    )
                } else {
                    TimerRingScreen(label = timer?.label.orEmpty(), onDismiss = ::dismiss)
                }
            }
        }
    }

    private fun startRinging(settings: Settings) {
        ringJob?.cancel()
        ringJob = lifecycleScope.launch {
            // The player is made on the main thread: a ringtone needs a Looper to play.
            val ring = buildRingtone()
            // The user may have dismissed the ring while the sound was loading.
            if (soundStopped) {
                runCatching { ring?.stop() }
                return@launch
            }
            ringtone = ring
            // A timer keeps no vibration setting, so its notification does the buzzing.
            if (ring == null || alarm?.vibrate == true) vibrate()
            if (settings.silenceAfterMinutes > 0) {
                delay(settings.silenceAfterMinutes * 60_000L)
                stopSound()
            }
        }
    }

    /** The alarm's sound, playing: its own sound first, else the phone's default alarm sound. */
    private fun buildRingtone(): Ringtone? = runCatching {
        val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val chosen = alarm?.sound?.let(Uri::parse)
        val sound = chosen?.let { RingtoneManager.getRingtone(this, it) }
            ?: RingtoneManager.getRingtone(this, default)
        sound?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            isLooping = true
            volume = 1f
            play()
        }
    }.onFailure { Log.w(TAG, "Could not play the sound", it) }.getOrNull()

    private fun vibrate() {
        vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator?.also { device ->
            runCatching { device.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 800), 0)) }
        }
    }

    private fun stopSound() {
        ringJob?.cancel()
        ringJob = null
        soundStopped = true
        RingAlert.cancel(this)
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
        ringtone = null
        vibrator = null
    }

    /**
     * Stops the ring. An alarm is put back for its next day, or turned off when it rings once.
     * A timer is written down as done, and its notification goes.
     */
    private fun dismiss() {
        stopSound()
        // This runs outside the screen's scope, so closing the screen cannot stop it.
        afterClose.launch {
            // The screen may be gone by now, so the work uses the app's own context.
            runCatching { RingAlert.dismiss(applicationContext, alarm, timer) }
                .onFailure { Log.w(TAG, "Could not save the end of the ring", it) }
        }
        finish()
    }

    /**
     * Rings again after the snooze length; the alarm's own next time is left alone. The system's
     * alarm is used up by the snooze, so an alarm that repeats is put back for its next day.
     */
    private fun snooze() {
        stopSound()
        val ringing = alarm ?: return finish()
        afterClose.launch {
            val app = applicationContext
            val minutes = SettingsStore.get(app).settings.first().snoozeMinutes
            runCatching { RingAlert.snooze(app, ringing, minutes) }
                .onFailure { Log.w(TAG, "Could not set the snooze", it) }
        }
        finish()
    }

    /** A second alarm or timer that rings now takes over this screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val next = Alarms.fromIntent(intent)
        val finished = Timers.ringingTimer(intent)
        if (next == null && finished == null) return
        stopSound()
        soundStopped = false
        alarm = next
        timer = finished
        finished?.let { Notifications.timerDone(this, it.id, it.label) }
        lifecycleScope.launch {
            val saved = settings ?: withContext(Dispatchers.IO) {
                SettingsStore.get(this@RingActivity).settings.first()
            }
            startRinging(saved)
        }
    }

    override fun onDestroy() {
        stopSound()
        super.onDestroy()
    }
}

/**
 * Opens the ring screen, and lets it open while the app is in the background: Android 14 and later
 * block such a start unless the maker of the PendingIntent allows it.
 */
internal fun ringScreenIntent(context: Context, intent: Intent): PendingIntent {
    val options = ActivityOptions.makeBasic()
        .setPendingIntentCreatorBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
        )
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        options.toBundle(),
    )
}

/** The ring as a screen: the activity reads the same ring as the receiver that started it. */
internal fun ringScreen(context: Context, ring: Intent): Intent =
    Intent(ring).setClass(context, RingActivity::class.java)

/** The ringing screen for an alarm: the time, the label, Snooze and Dismiss. */
@Composable
private fun AlarmRingScreen(
    alarm: Alarm,
    use24: Boolean,
    snoozeMinutes: Int,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    RingPage(
        icon = { Icon(Icons.Rounded.Alarm, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary) },
        title = TimeText.clock(alarm.hour, alarm.minute, use24),
        body = alarm.label.ifBlank { stringResource(R.string.alarm) },
        buttons = {
            if (alarm.snooze) {
                FilledTonalButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(64.dp)) {
                    Icon(Icons.Rounded.Snooze, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.snooze_minutes, snoozeMinutes))
                }
            }
            Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(64.dp), shape = CircleShape) {
                Icon(Icons.Rounded.Close, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dismiss))
            }
        },
    )
}

/** The ringing screen for a finished timer: "Time's up", its name, and Dismiss. */
@Composable
private fun TimerRingScreen(label: String, onDismiss: () -> Unit) {
    RingPage(
        icon = {
            Icon(
                Icons.Filled.HourglassBottom,
                null,
                Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = stringResource(R.string.timer_done_title),
        body = label.ifBlank { stringResource(R.string.timer) },
        buttons = {
            Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(64.dp), shape = CircleShape) {
                Icon(Icons.Rounded.Close, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dismiss))
            }
        },
    )
}

/** What both ring screens share: an icon, a large title, a line under it, and a row of buttons. */
@Composable
private fun RingPage(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    buttons: @Composable RowScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            icon()
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.displayLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                body,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(56.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), content = buttons)
        }
    }
}
