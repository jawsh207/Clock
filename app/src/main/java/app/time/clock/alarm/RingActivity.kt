package app.time.clock.alarm

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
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
import androidx.compose.material.icons.rounded.Add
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.data.Timer
import app.time.clock.data.VolumeButtons
import app.time.clock.ui.theme.ClockTheme
import app.time.clock.util.TimeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "Ring"

/**
 * The screen of a ringing alarm or a finished timer: the time, the label, Snooze and Dismiss.
 * The sound comes from RingService, so this screen can open at any time during a ring, or not at
 * all, and the ring is still heard.
 */
class RingActivity : ComponentActivity() {

    /** The alarm that rings, or null when a timer rings. */
    private var alarm by mutableStateOf<Alarm?>(null)

    /** The timer that has finished, or null when an alarm rings. */
    private var timer by mutableStateOf<Timer?>(null)

    /** The saved settings, and null until they are read. The screen shows the defaults until then. */
    private var settings by mutableStateOf<Settings?>(null)

    /** Work that must finish after the screen closes: saving the alarm, or setting the snooze. */
    private val afterClose = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Closes this screen when its own ring is over, so a ring that has gone quiet does not keep the
     * screen on. The message names the ring, so the screen of a newer ring stays.
     */
    private val silenced = object : BroadcastReceiver() {
        override fun onReceive(context: Context, message: Intent) {
            if (message.data != this@RingActivity.intent.data) return
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alarm = Alarms.fromIntent(intent)
        timer = Timers.ringingTimer(intent)
        if (alarm == null && timer == null) return finish()
        // The ring service says when the ring is over, so the screen can close then.
        ContextCompat.registerReceiver(
            this,
            silenced,
            IntentFilter(RingAlert.ACTION_SILENCED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Back must not leave the ring going with no way out, and must not drop it: it dismisses.
        onBackPressedDispatcher.addCallback(this) { dismiss() }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        timer?.let { Notifications.timerDone(this, it.id, it.label) }

        // The saved settings set the snooze length and the time format. The ring does not wait for
        // them: RingService is already sounding.
        lifecycleScope.launch {
            settings = withContext(Dispatchers.IO) {
                SettingsStore.get(this@RingActivity).settings.first()
            }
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
                    TimerRingScreen(label = timer?.label.orEmpty(), onAddMinute = ::addMinute, onDismiss = ::dismiss)
                }
            }
        }
    }

    /**
     * Stops the ring. An alarm is put back for its next day, or turned off when it rings once.
     * A timer is written down as done, and its notification goes.
     */
    private fun dismiss() {
        // The sound stops at once, and the work behind it finishes off the screen.
        RingAlert.cancel(applicationContext)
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
        RingAlert.cancel(applicationContext)
        val ringing = alarm ?: return finish()
        afterClose.launch {
            val app = applicationContext
            val minutes = SettingsStore.get(app).settings.first().snoozeMinutes
            runCatching { RingAlert.snooze(app, ringing, minutes) }
                .onFailure { Log.w(TAG, "Could not set the snooze", it) }
        }
        finish()
    }

    /** Stops the ring, and the timer counts down one more minute. */
    private fun addMinute() {
        RingAlert.cancel(applicationContext)
        val finished = timer ?: return finish()
        afterClose.launch {
            runCatching { TimerActions.addMinute(applicationContext, finished.id) }
                .onFailure { Log.w(TAG, "Could not add a minute", it) }
        }
        finish()
    }

    /**
     * The volume buttons do what Settings says while an alarm rings: change the volume, as
     * before, or snooze or dismiss it. Snooze only works for an alarm that may snooze; otherwise
     * the buttons keep changing the volume, so a press never ends an alarm the user did not ask
     * to end. A timer always keeps the volume.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val volumeKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!volumeKey) return super.onKeyDown(keyCode, event)
        val ringing = alarm ?: return super.onKeyDown(keyCode, event)
        val choice = settings?.volumeButtons ?: return super.onKeyDown(keyCode, event)
        when {
            choice == VolumeButtons.Dismiss -> if (event.repeatCount == 0) dismiss()
            choice == VolumeButtons.Snooze && ringing.snooze -> if (event.repeatCount == 0) snooze()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** The release of a button that ended the ring must not change the volume either. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val volumeKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        val ends = when (settings?.volumeButtons) {
            VolumeButtons.Dismiss -> alarm != null
            VolumeButtons.Snooze -> alarm?.snooze == true
            else -> false
        }
        return if (volumeKey && ends) true else super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(silenced) }
        super.onDestroy()
    }

    /** A second alarm or timer that rings now takes over this screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val next = Alarms.fromIntent(intent)
        val finished = Timers.ringingTimer(intent)
        if (next == null && finished == null) return
        alarm = next
        timer = finished
        finished?.let { Notifications.timerDone(this, it.id, it.label) }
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
    Intent(ring)
        .setClass(context, RingActivity::class.java)
        // The screen comes from the note, never from a touch of the user.
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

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

/** The ringing screen for a finished timer: "Time's up", its name, +1 min and Dismiss. */
@Composable
private fun TimerRingScreen(label: String, onAddMinute: () -> Unit, onDismiss: () -> Unit) {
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
            FilledTonalButton(onClick = onAddMinute, modifier = Modifier.weight(1f).height(64.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.plus_minute))
            }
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
