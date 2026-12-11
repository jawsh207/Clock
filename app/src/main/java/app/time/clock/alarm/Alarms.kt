package app.time.clock.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.util.Log
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.dataMoved
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private const val TAG = "Alarms"

/**
 * Alarms are handed to the system's alarm clock service, so they ring on time in Doze and sleep,
 * show the alarm icon in the status bar, and let the system show the next alarm.
 */
object Alarms {

    const val ACTION_RING = "app.time.clock.action.RING"

    /** Names the next alarm in the status bar. It carries nothing else, and rings nothing. */
    const val ACTION_NEXT = "app.time.clock.action.NEXT_ALARM"
    const val EXTRA_ID = "app.time.clock.extra.ID"
    const val EXTRA_HOUR = "app.time.clock.extra.HOUR"
    const val EXTRA_MINUTE = "app.time.clock.extra.MINUTE"
    const val EXTRA_LABEL = "app.time.clock.extra.LABEL"
    const val EXTRA_DAYS = "app.time.clock.extra.DAYS"
    const val EXTRA_VIBRATE = "app.time.clock.extra.VIBRATE"
    const val EXTRA_SNOOZE = "app.time.clock.extra.SNOOZE"
    const val EXTRA_SOUND = "app.time.clock.extra.SOUND"

    /** When [alarm] next rings, in milliseconds since 1970, or null when it is off. */
    fun nextTrigger(alarm: Alarm, now: Long = System.currentTimeMillis()): Long? {
        if (!alarm.enabled) return null
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (alarm.days.isEmpty()) {
            if (calendar.timeInMillis <= now) calendar.add(Calendar.DAY_OF_YEAR, 1)
            return calendar.timeInMillis
        }
        repeat(8) {
            if (calendar.timeInMillis > now && calendar.get(Calendar.DAY_OF_WEEK) in alarm.days) {
                return calendar.timeInMillis
            }
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    /** Hands [alarm] to the system alarm clock. Call it after every change to the alarm. */
    fun schedule(context: Context, alarm: Alarm) {
        val at = nextTrigger(alarm)
        if (!alarm.enabled || at == null) {
            cancel(context, alarm)
            return
        }
        set(context, alarm, at, "clock://alarm/${alarm.id}")
    }

    /**
     * Sends a repeating alarm to its next day as soon as it rings. The system uses up the alarm
     * when it fires, so this keeps the alarm set even when the ring screen never shows.
     */
    fun keepNext(context: Context, alarm: Alarm) {
        if (!alarm.repeats) return
        // A minute ahead, so the ring that just fired is never set again.
        val at = nextTrigger(alarm.copy(enabled = true), System.currentTimeMillis() + 60_000L) ?: return
        set(context, alarm, at, "clock://alarm/${alarm.id}")
    }

    /**
     * Sets [alarm] to ring at [at], and shows [at] as the next alarm in the status bar. The ring
     * is an exact alarm of its own, as in the system's clock app: the still intent that names the
     * next alarm reaches no service, so an alarm can never ring twice.
     */
    private fun set(context: Context, alarm: Alarm, at: Long, address: String) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            manager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                at,
                ring(context, alarm, address),
            )
        }.onFailure { Notifications.refused(context, R.string.alarm_not_set, it) }
        // The phone only loses the picture in the status bar if it refuses this one.
        runCatching {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(at, showAlarm(context)),
                still(context, address),
            )
        }.onFailure { Log.w(TAG, "Could not show the next alarm", it) }
    }

    /** Removes [alarm]'s pending ring, its next-alarm name, and any snooze of it. */
    fun cancel(context: Context, alarm: Alarm) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        listOf("clock://alarm/${alarm.id}", "clock://snooze/${alarm.id}").forEach { address ->
            manager.cancel(ring(context, alarm, address))
            manager.cancel(still(context, address))
            // An alarm set by an older version still holds a receiver intent. Clear that too.
            manager.cancel(legacyRing(context, address))
        }
    }

    /** Rings [alarm] again in [minutes], without touching its own next time. */
    fun snooze(context: Context, alarm: Alarm, minutes: Int) {
        set(context, alarm, System.currentTimeMillis() + minutes * 60_000L, "clock://snooze/${alarm.id}")
    }

    /**
     * Notes that [alarm] rang and was never dismissed, so the alarm list says it was missed. An
     * alarm that rings once has rung for the last time, so it is turned off as well: its switch
     * must not say it will ring again. The save runs off the main thread, and a failure only
     * leaves the list as it was.
     */
    fun noteMissed(context: Context, alarm: Alarm) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val store = AlarmStore.get(app)
                val saved = store.get(alarm.id) ?: return@runCatching
                val once = !saved.repeats && saved.enabled
                if (!saved.missed || once) store.upsert(saved.copy(enabled = !once, missed = true))
            }.onFailure { Log.w(TAG, "Could not note the missed alarm", it) }
        }
    }

    /** Puts every alarm back in the system alarm clock. Used after a reboot or a clock change. */
    suspend fun rescheduleAll(context: Context) {
        runCatching {
            AlarmStore.get(context).alarms.first().forEach { alarm ->
                if (alarm.enabled) schedule(context, alarm) else cancel(context, alarm)
            }
        }.onFailure { Log.w(TAG, "Could not read the stored alarms", it) }
    }

    /** The alarm in a ring intent, as sent by [ring]. */
    fun fromIntent(intent: Intent): Alarm? {
        if (!intent.hasExtra(EXTRA_ID)) return null
        return Alarm(
            id = intent.getLongExtra(EXTRA_ID, 0L),
            hour = intent.getIntExtra(EXTRA_HOUR, 0),
            minute = intent.getIntExtra(EXTRA_MINUTE, 0),
            days = intent.getIntArrayExtra(EXTRA_DAYS)?.toSet().orEmpty(),
            label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
            vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true),
            snooze = intent.getBooleanExtra(EXTRA_SNOOZE, true),
            sound = intent.getStringExtra(EXTRA_SOUND)?.takeIf { it.isNotBlank() },
        )
    }

    /** Opens the app's alarm list when the user taps the next alarm in the status bar. */
    private fun showAlarm(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).setAction(AlarmClock.ACTION_SHOW_ALARMS),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun ring(context: Context, alarm: Alarm, address: String): PendingIntent =
        PendingIntent.getForegroundService(context, 0, ringIntent(context, alarm, address), RING_FLAGS)

    /**
     * The still intent that names the next alarm in the status bar. It reaches RingReceiver,
     * which ignores it: the ring is set apart, so this one never starts a service.
     */
    private fun still(context: Context, address: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RingReceiver::class.java).setAction(ACTION_NEXT).setData(Uri.parse(address)),
        RING_FLAGS,
    )

    /**
     * The intent that rings [alarm] at [address]. It goes to RingService itself, as the system's
     * own clock app does: the hop through a receiver can be lost when the phone is short of memory,
     * and then the alarm does not ring.
     */
    private fun ringIntent(context: Context, alarm: Alarm, address: String): Intent =
        Intent(context, RingService::class.java).apply {
            action = RingService.ACTION_RING
            // A different address per alarm, so one alarm never replaces another's ring.
            data = Uri.parse(address)
            putExtra(EXTRA_ID, alarm.id)
            putExtra(EXTRA_HOUR, alarm.hour)
            putExtra(EXTRA_MINUTE, alarm.minute)
            putExtra(EXTRA_LABEL, alarm.label)
            putExtra(EXTRA_DAYS, alarm.days.toIntArray())
            putExtra(EXTRA_VIBRATE, alarm.vibrate)
            putExtra(EXTRA_SNOOZE, alarm.snooze)
            alarm.sound?.let { putExtra(EXTRA_SOUND, it) }
        }

    /** The receiver intent of an older version, kept only so its alarms can be cancelled. */
    private fun legacyRing(context: Context, address: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, RingReceiver::class.java)
                .setAction(ACTION_RING)
                .setData(Uri.parse(address)),
            RING_FLAGS,
        )
}

/**
 * Alarm clock apps put their alarms back after a reboot, and after the time or the time zone
 * changes: the system drops alarm clock alarms in those cases.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val boot = action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        if (!boot && action != Intent.ACTION_TIME_CHANGED && action != Intent.ACTION_TIMEZONE_CHANGED) {
            return
        }
        // Before the first unlock the old data may still be on storage the phone cannot read, so
        // there is nothing to put back yet. The unlock sends BOOT_COMPLETED again, and that pass
        // does the work, with the data moved and readable.
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED && !dataMoved(context)) return
        val pending = goAsync()
        Thread {
            try {
                runBlocking {
                    Alarms.rescheduleAll(context)
                    Timers.rescheduleAll(context, afterReboot = boot)
                }
            } catch (error: Exception) {
                Log.w(TAG, "Could not put the alarms and timers back", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
