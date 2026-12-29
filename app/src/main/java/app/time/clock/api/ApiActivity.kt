package app.time.clock.api

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.util.Log
import android.widget.Toast
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.alarm.Alarms
import app.time.clock.alarm.RingAlert
import app.time.clock.alarm.RingService
import app.time.clock.alarm.Timers
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.SettingsStore
import app.time.clock.data.Timer
import app.time.clock.data.TimerStore
import app.time.clock.util.TimeText
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "ApiActivity"

/**
 * Work that outlives the screen: the screen closes at once, and saving the alarm or timer goes on.
 * The app's process stays up while it runs, because the system keeps a just-used app alive.
 */
private val work = CoroutineScope(
    SupervisorJob() + Dispatchers.IO +
        // A failed save is logged: it must never crash the app while an alarm may be ringing.
        CoroutineExceptionHandler { _, error -> Log.w(TAG, "Could not finish the request", error) },
)

/**
 * Takes Android's standard clock requests, so a voice assistant or another app can set an alarm
 * or a timer, or dismiss or snooze one that rings: "set an alarm for 7", "set a timer for 5
 * minutes", "turn off my 7 o'clock alarm", "snooze". The system lets only apps that hold the
 * SET_ALARM permission send these, so no app can quietly change the alarms without it.
 *
 * The screen has no look of its own: it reads the request, hands the work on, and closes before
 * it is drawn. A request that asks to see the app, or that lacks a time or a length, opens the
 * right tab instead.
 */
class ApiActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = intent
        // A screen with no look must close before it shows, so the request is read here and the
        // slow part (saving, setting the system alarm) runs on after it closes.
        runCatching {
            when (request?.action) {
                AlarmClock.ACTION_SET_ALARM -> setAlarm(request)
                AlarmClock.ACTION_SET_TIMER -> setTimer(request)
                AlarmClock.ACTION_DISMISS_ALARM -> dismissAlarm(request)
                AlarmClock.ACTION_SNOOZE_ALARM -> snoozeAlarm(request)
                AlarmClock.ACTION_DISMISS_TIMER -> dismissTimer()
            }
        }.onFailure { Log.w(TAG, "Could not handle ${request?.action}", it) }
        finish()
    }

    /**
     * "Set an alarm for 7:30". With no hour the request names no alarm, so the new-alarm screen
     * opens to finish it. The same alarm asked for again is turned on, not added twice.
     */
    private fun setAlarm(request: Intent) {
        if (!request.hasExtra(AlarmClock.EXTRA_HOUR)) {
            openApp(Intent(AlarmClock.ACTION_SHOW_ALARMS).putExtra(EXTRA_NEW, true))
            return
        }
        val hour = to24Hour(request.getIntExtra(AlarmClock.EXTRA_HOUR, -1), isPm(request)) ?: return
        val minute = request.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).takeIf { it in 0..59 } ?: return
        val days = requestDays(request.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS))
        val label = request.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim()
        val vibrate = request.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true)
        // The app has no silent alarm, so "silent" keeps the phone's default sound.
        val sound = request.getStringExtra(AlarmClock.EXTRA_RINGTONE)
            ?.takeIf { it.isNotBlank() && it != AlarmClock.VALUE_RINGTONE_SILENT }
        val showApp = !request.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val app = applicationContext
        work.launch {
            val store = AlarmStore.get(app)
            val same = sameAlarm(store.alarms.first(), hour, minute, days, label)
            val now = System.currentTimeMillis()
            val alarm = same?.copy(enabled = true, missed = false, skipAt = null, setAt = now) ?: Alarm(
                id = now,
                setAt = now,
                hour = hour,
                minute = minute,
                days = days,
                label = label,
                vibrate = vibrate,
                sound = sound,
            )
            store.upsert(alarm)
            Alarms.schedule(app, alarm)
            val use24 = TimeText.use24Hour(app, SettingsStore.get(app).settings.first().timeFormat)
            say(app, app.getString(R.string.alarm_set_for, TimeText.clock(hour, minute, use24)))
        }
        if (showApp) openApp(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    /** True for "PM", false for "AM", null when the hour is on a 24-hour clock. */
    private fun isPm(request: Intent): Boolean? =
        if (request.hasExtra(AlarmClock.EXTRA_IS_PM)) request.getBooleanExtra(AlarmClock.EXTRA_IS_PM, false) else null

    /**
     * "Set a timer for 5 minutes" starts it at once. With no length, the Timer tab opens with
     * the wheels out, so the user picks one.
     */
    private fun setTimer(request: Intent) {
        val showApp = !request.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val length = if (request.hasExtra(AlarmClock.EXTRA_LENGTH)) {
            timerMillis(request.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        } else {
            null
        }
        if (length == null) {
            openApp(timerTab().putExtra(EXTRA_NEW, true))
            return
        }
        val label = request.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim()
        val app = applicationContext
        // Both clocks are read now, so the time spent saving does not shorten the timer.
        val wall = System.currentTimeMillis()
        val phone = SystemClock.elapsedRealtime()
        work.launch {
            val timer = Timer(
                id = wall,
                label = label,
                totalMillis = length,
                endAt = wall + length,
                endAtElapsed = phone + length,
            )
            TimerStore.get(app).upsert(timer)
            Timers.schedule(app, timer)
            say(app, app.getString(R.string.timer_set_for, TimeText.duration(length)))
        }
        if (showApp) openApp(timerTab())
    }

    /**
     * "Dismiss the alarm": the alarm that rings stops, as with its own Dismiss button. A request
     * that names alarms by time, by label, the next one or all of them turns those off. With
     * neither, the alarm list opens so the user can pick.
     */
    private fun dismissAlarm(request: Intent) {
        val query = dismissQuery(request)
        val ring = RingService.ringing
        val ringingAlarm = ring?.let(Alarms::fromIntent)
        val app = applicationContext
        if (ringingAlarm != null && (query == null || ringingMatches(ringingAlarm, query))) {
            work.launch {
                RingAlert.dismiss(app, ringingAlarm, null)
                say(app, app.getString(R.string.alarm_dismissed))
            }
            return
        }
        if (query == null) {
            openApp(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            return
        }
        work.launch {
            val store = AlarmStore.get(app)
            val off = alarmsToDismiss(store.alarms.first(), query, System.currentTimeMillis())
            off.forEach { alarm ->
                store.upsert(alarm.copy(enabled = false, missed = false, snoozedUntil = null))
                Alarms.cancel(app, alarm)
            }
            say(
                app,
                if (off.isEmpty()) app.getString(R.string.no_matching_alarm)
                else app.resources.getQuantityString(R.plurals.alarms_turned_off, off.size, off.size),
            )
        }
    }

    /** True when the ringing alarm is one that [query] names. */
    private fun ringingMatches(alarm: Alarm, query: DismissQuery): Boolean = when (query) {
        is DismissQuery.AtTime -> alarm.hour == query.hour && alarm.minute == query.minute
        is DismissQuery.WithLabel -> alarm.label.contains(query.text.trim(), ignoreCase = true)
        DismissQuery.Next, DismissQuery.All -> true
    }

    /** The alarms a dismiss request names, or null when it names none. */
    private fun dismissQuery(request: Intent): DismissQuery? =
        when (request.getStringExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE)) {
            AlarmClock.ALARM_SEARCH_MODE_TIME -> {
                val hour = to24Hour(request.getIntExtra(AlarmClock.EXTRA_HOUR, -1), isPm(request))
                val minute = request.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
                hour?.let { DismissQuery.AtTime(it, minute) }
            }

            AlarmClock.ALARM_SEARCH_MODE_LABEL ->
                request.getStringExtra(AlarmClock.EXTRA_MESSAGE)?.let { DismissQuery.WithLabel(it) }

            AlarmClock.ALARM_SEARCH_MODE_NEXT -> DismissQuery.Next
            AlarmClock.ALARM_SEARCH_MODE_ALL -> DismissQuery.All
            else -> null
        }

    /** "Snooze": the alarm that rings goes quiet and rings again after the snooze length. */
    private fun snoozeAlarm(request: Intent) {
        val alarm = RingService.ringing?.let(Alarms::fromIntent)
        val app = applicationContext
        if (alarm == null) {
            say(app, getString(R.string.no_alarm_ringing))
            return
        }
        val asked = request.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 0).takeIf { it in 1..60 }
        work.launch {
            val minutes = asked ?: SettingsStore.get(app).settings.first().snoozeMinutes
            RingAlert.snooze(app, alarm, minutes)
            say(app, app.getString(R.string.snoozed_for, minutes))
        }
    }

    /** "Stop the timer": the timer that rings stops and is marked done. */
    private fun dismissTimer() {
        val timer = RingService.ringing?.let(Timers::ringingTimer)
        val app = applicationContext
        if (timer == null) {
            say(app, getString(R.string.no_timer_ringing))
            return
        }
        work.launch {
            RingAlert.dismiss(app, null, timer)
            say(app, app.getString(R.string.timer_dismissed))
        }
    }

    private fun timerTab(): Intent = Intent(AlarmClock.ACTION_SHOW_TIMERS)

    /** Opens the app's main screen for [request]: a tab, and maybe the new-alarm screen. */
    private fun openApp(request: Intent) {
        val open = request.setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(open) }.onFailure { Log.w(TAG, "Could not open the app", it) }
    }

    companion object {
        /** Asks the main screen to open the new-alarm screen, or the timer wheels. */
        const val EXTRA_NEW = "app.time.clock.extra.NEW"
    }
}

/** A short word to say it is done, as Android's own clock app gives; the screen is already gone. */
private fun say(context: Context, text: String) {
    Handler(Looper.getMainLooper()).post {
        runCatching { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }
}
