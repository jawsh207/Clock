package app.time.clock.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.ui.theme.ClockTheme
import app.time.clock.util.TimeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Rings an alarm: over the lock screen, with the screen on, playing the system alarm sound and
 * (if the alarm asks for it) vibrating. The sound goes quiet after the "Silence after" setting
 * but the screen stays until the alarm is dismissed or snoozed.
 */
class RingActivity : ComponentActivity() {

    private var alarm: Alarm? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var soundStopped = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ringing = Alarms.fromIntent(intent)
        if (ringing == null) {
            finish()
            return
        }
        alarm = ringing
        // Back must not leave the alarm ringing with no way out, and must not drop it: it dismisses.
        onBackPressedDispatcher.addCallback(this) { dismiss() }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            // The settings are read once here, off the main thread, and the sound and the screen
            // both use them.
            val settings by produceState(initialValue = Settings()) {
                value = withContext(Dispatchers.IO) { SettingsStore.get(this@RingActivity).settings.first() }
            }
            // Starts once, even when the saved settings equal the defaults above.
            var ringingStarted by remember { mutableStateOf(false) }
            LaunchedEffect(settings) {
                if (!ringingStarted) {
                    ringingStarted = true
                    startRinging(settings)
                }
            }
            val use24 = TimeText.use24Hour(this, settings.timeFormat)
            ClockTheme {
                RingScreen(
                    alarm = ringing,
                    use24 = use24,
                    snoozeMinutes = settings.snoozeMinutes,
                    onSnooze = ::snooze,
                    onDismiss = ::dismiss,
                )
            }
        }
    }

    private fun startRinging(settings: Settings) {
        soundStopped = false
        lifecycleScope.launch {
            // Loading a sound opens a media player, so it goes off the main thread.
            val ring = withContext(Dispatchers.IO) { buildRingtone() }
            // The user may have dismissed the alarm while the sound was loading.
            if (soundStopped) {
                runCatching { ring?.stop() }
                return@launch
            }
            ringtone = ring
            if (ring == null || alarm?.vibrate == true) {
                // No alarm sound, or the alarm asks to vibrate as well.
                vibrate()
            }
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
    }.getOrNull()

    private fun vibrate() {
        vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator?.also { device ->
            runCatching { device.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 800), 0)) }
        }
    }

    private fun stopSound() {
        soundStopped = true
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
        ringtone = null
        vibrator = null
    }

    /** The alarm stays ringing until it is dismissed; then it is put back for its next day. */
    private fun dismiss() {
        val ringing = alarm ?: return finish()
        stopSound()
        lifecycleScope.launch(Dispatchers.IO) {
            val store = AlarmStore.get(this@RingActivity)
            val saved = store.get(ringing.id)
            when {
                saved == null -> Unit
                saved.repeats -> Alarms.schedule(this@RingActivity, saved)
                // A one-time alarm is turned off once it has rung.
                else -> {
                    store.upsert(saved.copy(enabled = false))
                    Alarms.cancel(this@RingActivity, saved)
                }
            }
        }
        finish()
    }

    /** Rings again after the snooze length; the alarm's own next time is left alone. */
    private fun snooze() {
        val ringing = alarm ?: return finish()
        stopSound()
        lifecycleScope.launch(Dispatchers.IO) {
            val minutes = SettingsStore.get(this@RingActivity).settings.first().snoozeMinutes
            Alarms.snooze(this@RingActivity, ringing, minutes)
        }
        finish()
    }

    override fun onDestroy() {
        stopSound()
        super.onDestroy()
    }
}

/** The ringing screen: the time, the alarm's label, and Snooze and Dismiss. */
@Composable
private fun RingScreen(
    alarm: Alarm,
    use24: Boolean,
    snoozeMinutes: Int,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Rounded.Alarm,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                TimeText.clock(alarm.hour, alarm.minute, use24),
                style = MaterialTheme.typography.displayLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                alarm.label.ifBlank { stringResource(app.time.clock.R.string.alarm) },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(56.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (alarm.snooze) {
                    FilledTonalButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(64.dp)) {
                        Icon(Icons.Rounded.Snooze, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(app.time.clock.R.string.snooze_minutes, snoozeMinutes))
                    }
                }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(64.dp), shape = CircleShape) {
                    Icon(Icons.Rounded.Close, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(app.time.clock.R.string.dismiss))
                }
            }
        }
    }
}
