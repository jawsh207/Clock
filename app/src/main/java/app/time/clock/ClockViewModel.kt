package app.time.clock

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.time.clock.alarm.Alarms
import app.time.clock.alarm.RingService
import app.time.clock.alarm.Timers
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.data.TimeFormat
import app.time.clock.data.Timer
import app.time.clock.data.TimerPreset
import app.time.clock.data.TimerStore
import app.time.clock.data.WorldClockStore
import app.time.clock.data.defaultZones
import app.time.clock.data.zoneIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A running stopwatch. [laps] holds the elapsed time at each lap, oldest first. */
data class StopwatchState(
    val elapsedMillis: Long = 0L,
    val running: Boolean = false,
    val laps: List<Long> = emptyList(),
)

class ClockViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val alarmStore = AlarmStore.get(context)
    private val settingsStore = SettingsStore.get(context)
    private val timerStore = TimerStore.get(context)
    private val worldClockStore = WorldClockStore.get(context)

    val alarms: StateFlow<List<Alarm>> = alarmStore.alarms
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<Settings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    // World clock

    /**
     * The places the clock shows, as zone ids. The default places show until the user changes
     * them, and they are also the first value, so the tab never flashes an empty list.
     */
    val places: StateFlow<List<String>> = worldClockStore.zones
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), defaultZones())

    /** Every place the picker offers. Worked out once, off the main thread. */
    val offeredZones: StateFlow<List<String>> = flow {
        emit(withContext(Dispatchers.IO) { zoneIds() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addPlace(zone: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { worldClockStore.add(zone) }
        }
    }

    fun removePlace(zone: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { worldClockStore.remove(zone) }
        }
    }

    // Alarms

    /** Saves the alarm and puts it in (or takes it out of) the system alarm clock. */
    fun save(alarm: Alarm) {
        // A saved alarm is one the user has just seen, so it is no longer missed.
        val saved = alarm.copy(missed = false)
        viewModelScope.launch {
            // Saving and the system alarm clock call are slow: keep them off the main thread.
            withContext(Dispatchers.IO) {
                alarmStore.upsert(saved)
                if (saved.enabled) Alarms.schedule(context, saved) else Alarms.cancel(context, saved)
            }
        }
    }

    fun setEnabled(alarm: Alarm, enabled: Boolean) = save(alarm.copy(enabled = enabled))

    fun delete(alarm: Alarm) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                alarmStore.delete(alarm.id)
                Alarms.cancel(context, alarm)
            }
        }
    }

    // Settings

    fun setSnoozeMinutes(minutes: Int) {
        viewModelScope.launch { settingsStore.setSnoozeMinutes(minutes) }
    }

    fun setSilenceAfterMinutes(minutes: Int) {
        viewModelScope.launch { settingsStore.setSilenceAfterMinutes(minutes) }
    }

    fun setTimeFormat(format: TimeFormat) {
        viewModelScope.launch { settingsStore.setTimeFormat(format) }
    }

    fun setCrescendo(on: Boolean) {
        viewModelScope.launch { settingsStore.setCrescendo(on) }
    }

    // Timers: the saved list, and the time the screens count down from.

    val timers: StateFlow<List<Timer>> = timerStore.timers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Timers saved by name, such as a 7 minute "Egg" timer, to start again. */
    val presets: StateFlow<List<TimerPreset>> = timerStore.presets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _now = MutableStateFlow(SystemClock.elapsedRealtime())

    /** The phone's own clock, which a running timer counts down to. It stays put while none runs. */
    val now: StateFlow<Long> = _now.asStateFlow()

    /** The wall clock, to the minute: what the clock face and the next alarm's countdown show. */
    private val _minuteNow = MutableStateFlow(minuteOf(System.currentTimeMillis()))
    val minuteNow: StateFlow<Long> = _minuteNow.asStateFlow()

    /** Timer ids are never reused, even when two timers start in the same millisecond. */
    private var lastTimerId = 0L

    private fun nextTimerId(): Long {
        lastTimerId = maxOf(System.currentTimeMillis(), lastTimerId + 1)
        return lastTimerId
    }

    /** Starts a new timer with a saved name, and hands its end to the system. */
    fun startTimer(label: String, totalMillis: Long) {
        if (totalMillis <= 0L) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val phone = SystemClock.elapsedRealtime()
            val timer = Timer(
                id = nextTimerId(),
                label = label.trim(),
                totalMillis = totalMillis,
                endAt = now + totalMillis,
                endAtElapsed = phone + totalMillis,
            )
            _now.value = phone
            withContext(Dispatchers.IO) {
                timerStore.upsert(timer)
                Timers.schedule(context, timer)
            }
        }
    }

    fun pauseTimer(timer: Timer) {
        viewModelScope.launch {
            val left = timer.remaining(SystemClock.elapsedRealtime())
            if (left <= 0L) return@launch
            val paused = timer.copy(endAt = null, endAtElapsed = null, remainingMillis = left)
            withContext(Dispatchers.IO) {
                timerStore.upsert(paused)
                Timers.cancel(context, timer)
            }
        }
    }

    fun resumeTimer(timer: Timer) {
        viewModelScope.launch {
            if (timer.running || timer.remainingMillis <= 0L) return@launch
            val now = System.currentTimeMillis()
            val phone = SystemClock.elapsedRealtime()
            val resumed = timer.copy(
                endAt = now + timer.remainingMillis,
                endAtElapsed = phone + timer.remainingMillis,
                remainingMillis = 0L,
            )
            _now.value = phone
            withContext(Dispatchers.IO) {
                timerStore.upsert(resumed)
                Timers.schedule(context, resumed)
            }
        }
    }

    /** Saves the picked name and length, so the timer can be started again later. */
    fun savePreset(label: String, totalMillis: Long) {
        if (totalMillis <= 0L) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                timerStore.upsertPreset(TimerPreset(label = label.trim(), totalMillis = totalMillis))
            }
        }
    }

    fun deletePreset(preset: TimerPreset) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { timerStore.deletePreset(preset.label, preset.totalMillis) }
        }
    }

    /**
     * Removes a timer, running or done, and its notification. A done timer may still be ringing,
     * and its card's Dismiss must stop that sound too, as the ring screen's Dismiss does.
     */
    fun deleteTimer(timer: Timer) {
        if (timer.done(SystemClock.elapsedRealtime())) RingService.stopRing(context, Timers.address(timer.id))
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                timerStore.delete(timer.id)
                Timers.cancel(context, timer)
            }
        }
    }

    // Stopwatch

    private val _stopwatch = MutableStateFlow(StopwatchState())
    val stopwatch: StateFlow<StopwatchState> = _stopwatch.asStateFlow()

    private var stopwatchBase = 0L
    private var stopwatchStartedAt = 0L

    fun startStopwatch() {
        if (_stopwatch.value.running) return
        stopwatchStartedAt = SystemClock.elapsedRealtime()
        _stopwatch.update { it.copy(running = true) }
    }

    fun pauseStopwatch() {
        if (!_stopwatch.value.running) return
        stopwatchBase = stopwatchElapsed()
        _stopwatch.update { it.copy(elapsedMillis = stopwatchBase, running = false) }
    }

    fun resetStopwatch() {
        stopwatchBase = 0L
        _stopwatch.value = StopwatchState()
    }

    /** Adds a lap at the current time. Laps are split apart when they are shown. */
    fun lap() {
        if (!_stopwatch.value.running) return
        val total = stopwatchElapsed()
        _stopwatch.update { it.copy(laps = it.laps + total) }
    }

    private fun stopwatchElapsed(): Long =
        stopwatchBase + if (_stopwatch.value.running) SystemClock.elapsedRealtime() - stopwatchStartedAt else 0L

    /**
     * Ids of the timers that are already written down as done. A timer id is never used again, so
     * each one is written once, even while the app is in the background and the list stands still.
     */
    private val finished = mutableSetOf<Long>()

    /** A timer that has reached 0 becomes a done timer: it keeps its place until it is dismissed. */
    private fun markTimerDone(timer: Timer) {
        if (!finished.add(timer.id)) return
        viewModelScope.launch {
            val saved = runCatching {
                withContext(Dispatchers.IO) { timerStore.finish(timer.id) }
            }.isSuccess
            // A write that failed is tried again on the next tick.
            if (!saved) finished.remove(timer.id)
        }
    }

    init {
        // The system forgets an app's alarms when the app is force stopped, and nothing else
        // would set them again before the next reboot. So every start puts the alarms and the
        // running timers back. A timer saved by an older version knows only its wall-clock end,
        // and gets the phone's own clock here too; one that ended while the app was closed is done.
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                Alarms.rescheduleAll(context)
                Timers.rescheduleAll(context, afterReboot = false)
            }
        }
        // The app's only clock. Every tab reads it: the clock face and the next alarm countdown
        // take the minute, and a running timer or stopwatch takes the fast value.
        // A screen collects these only while it is shown, so with the app in the background no
        // one does: the clock then waits, instead of waking the phone up to 30 times a second.
        val watched = combine(
            _now.subscriptionCount,
            _minuteNow.subscriptionCount,
            _stopwatch.subscriptionCount,
        ) { a, b, c -> a + b + c > 0 }
        viewModelScope.launch {
            while (isActive) {
                watched.first { it }
                val wall = System.currentTimeMillis()
                val clock = SystemClock.elapsedRealtime()
                val running = timers.value.filter { it.running }
                running.filter { it.remaining(clock) == 0L }.forEach(::markTimerDone)
                // It moves on while any timer runs, so the last tick shows "Time's up".
                if (running.isNotEmpty()) _now.value = clock
                // A StateFlow drops the same value, so this only reaches the screens on a new minute.
                _minuteNow.value = minuteOf(wall)
                if (_stopwatch.value.running) {
                    _stopwatch.update { it.copy(elapsedMillis = stopwatchElapsed()) }
                }
                // Fast for the stopwatch, steady for a countdown, and a walk to the next whole
                // second while nothing runs, so the minute turns over on time.
                delay(
                    when {
                        _stopwatch.value.running -> 33
                        running.isNotEmpty() -> 200
                        else -> 1_000L - wall % 1_000L
                    },
                )
            }
        }
    }
}

/** The start of the minute that [time] falls in. */
private fun minuteOf(time: Long): Long = time - time % 60_000L
