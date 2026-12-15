package app.time.clock.dream

import android.service.dreams.DreamService
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.time.clock.alarm.Alarms
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.ui.night.NightClock
import app.time.clock.ui.theme.ClockTheme
import app.time.clock.util.TimeText
import kotlinx.coroutines.delay

/**
 * The screen saver: Android shows it while the phone charges or sits in a dock, when the user
 * picks "Clock" under Settings › Display › Screen saver. It shows the night clock, always in the
 * dark theme, at low brightness, and a touch ends it.
 *
 * A screen saver is a service, not an activity, so it gives the Compose view the lifecycle and
 * saved-state owners an activity would.
 */
class NightClockDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {

    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        // Low brightness: a bedside clock should not light up the room.
        isScreenBright = false
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@NightClockDream)
            setViewTreeSavedStateRegistryOwner(this@NightClockDream)
            setContent { DreamContent() }
        }
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onDreamingStopped() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    @Composable
    private fun DreamContent() {
        val settings by remember { SettingsStore.get(this).settings }.collectAsStateWithLifecycle(Settings())
        val alarms by remember { AlarmStore.get(this).alarms }.collectAsStateWithLifecycle(emptyList())
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        // Once a second, on the second, for the blinking colon.
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000L - now % 1_000L)
            }
        }
        val minute = now / 60_000L
        val next = remember(alarms, minute) { alarms.mapNotNull { Alarms.nextTrigger(it, now) }.minOrNull() }
        ClockTheme(darkTheme = true) {
            NightClock(now = now, use24 = TimeText.use24Hour(this, settings.timeFormat), nextAlarm = next)
        }
    }
}
