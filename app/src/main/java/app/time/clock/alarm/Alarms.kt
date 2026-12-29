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
import app.time.clock.data.BootStore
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

    /** The name of the next alarm that an older version put in the status bar. It rings nothing. */
    const val ACTION_NEXT = "app.time.clock.action.NEXT_ALARM"
    const val EXTRA_ID = "app.time.clock.extra.ID"
    const val EXTRA_HOUR = "app.time.clock.extra.HOUR"
    const val EXTRA_MINUTE = "app.time.clock.extra.MINUTE"
    const val EXTRA_LABEL = "app.time.clock.extra.LABEL"
    const val EXTRA_DAYS = "app.time.clock.extra.DAYS"
    const val EXTRA_VIBRATE = "app.time.clock.extra.VIBRATE"
    const val EXTRA_SNOOZE = "app.time.clock.extra.SNOOZE"
    const val EXTRA_SOUND = "app.time.clock.extra.SOUND"
    const val EXTRA_SKIP = "app.time.clock.extra.SKIP"

    /**
     * When [alarm] next rings, in milliseconds since 1970, or null when it is off. A ring the
     * user skipped is passed over, so the one after it is next.
     */
    fun nextTrigger(alarm: Alarm, now: Long = System.currentTimeMillis()): Long? {
        val first = firstTrigger(alarm, now) ?: return null
        val skip = alarm.skipAt ?: return first
        return if (first == skip) firstTrigger(alarm, skip) else first
    }

    /** The next ring of [alarm] after [now], skipped or not. */
    fun firstTrigger(alarm: Alarm, now: Long = System.currentTimeMillis()): Long? {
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
        Upcoming.arm(context, alarm, at)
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
        Upcoming.arm(context, alarm, at)
    }

    /**
     * Sets [alarm] to ring at [at], as the system's clock app does: the ring is one alarm clock
     * entry. That entry rings on time in sleep, and the same entry names the next alarm in the
     * status bar. The system names the soonest of these entries, so the status bar always names
     * the soonest alarm that will ring.
     */
    private fun set(context: Context, alarm: Alarm, at: Long, address: String) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        // An older version named the next alarm in an entry of its own. Clear it, so only the
        // entry that rings is left and the status bar cannot hold an older time.
        runCatching { manager.cancel(legacyStill(context, address)) }
        runCatching {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(at, showAlarm(context)),
                ring(context, alarm, address),
            )
        }.onFailure { Notifications.refused(context, R.string.alarm_not_set, it) }
    }

    /**
     * Removes [alarm]'s pending ring, any snooze of it, its upcoming-alarm note, and any name an
     * older version left.
     */
    fun cancel(context: Context, alarm: Alarm) {
        Upcoming.disarm(context, alarm.id)
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        listOf("clock://alarm/${alarm.id}", "clock://snooze/${alarm.id}").forEach { address ->
            manager.cancel(ring(context, alarm, address))
            manager.cancel(legacyStill(context, address))
            // An alarm set by an older version still holds a receiver intent. Clear that too.
            manager.cancel(legacyRing(context, address))
        }
    }

    /** Rings [alarm] again at [at], without touching its own next time. */
    fun snooze(context: Context, alarm: Alarm, at: Long) {
        set(context, alarm, at, "clock://snooze/${alarm.id}")
    }

    /**
     * Notes that [alarm] rang and was never dismissed, so the alarm list says it was missed. An
     * alarm that rings once has rung for the last time, so it is turned off as well: its switch
     * must not say it will ring again, and any ring the system still holds for it is removed. The
     * save runs off the main thread, and a failure only leaves the list as it was.
     */
    fun noteMissed(context: Context, alarm: Alarm) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val store = AlarmStore.get(app)
                val saved = store.get(alarm.id) ?: return@runCatching
                val once = !saved.repeats && saved.enabled
                if (!saved.missed || once) store.upsert(saved.copy(enabled = !once, missed = true))
                // A start of the app or a reboot may have set it again for tomorrow: take that back.
                if (once) cancel(app, saved)
            }.onFailure { Log.w(TAG, "Could not note the missed alarm", it) }
        }
    }

    /**
     * Puts every alarm back in the system alarm clock. Used after a reboot or a clock change, and
     * at each start of the app: the system drops an app's alarms when it is force stopped. A
     * snooze that is still to ring goes back too, and [restored] says what a missed alarm becomes.
     */
    suspend fun rescheduleAll(context: Context, clockChanged: Boolean) {
        runCatching {
            val store = AlarmStore.get(context)
            val now = System.currentTimeMillis()
            store.alarms.first().forEach { alarm ->
                // Its own end says what becomes of an alarm that rings right now.
                if (RingService.ringing?.let(::fromIntent)?.id == alarm.id) return@forEach
                val saved = store.update(alarm.id) { restored(it, now, clockChanged) } ?: return@forEach
                if (!saved.enabled) {
                    cancel(context, saved)
                    return@forEach
                }
                // A one-time alarm that is snoozed has only the snooze left to ring.
                if (!overdue(saved, now)) schedule(context, saved)
                saved.snoozedUntil?.takeIf { it > now }?.let { snooze(context, saved, it) }
            }
        }.onFailure { Log.w(TAG, "Could not read the stored alarms", it) }
    }

    /** True when [alarm] rings once and its time has passed since it was set. */
    fun overdue(alarm: Alarm, now: Long): Boolean {
        if (!alarm.enabled || alarm.repeats) return false
        val due = firstTrigger(alarm, alarm.setAt ?: return false) ?: return false
        return due <= now
    }

    /**
     * [alarm] as it should be after a reboot, an app start or a clock change. One that rings once
     * and could not ring at its time, because the phone was off or the app was force stopped, is
     * missed and turned off: it must not ring a day late. After a clock change ([clockChanged])
     * its time was not missed but moved, so it counts from the new time instead.
     */
    fun restored(alarm: Alarm, now: Long, clockChanged: Boolean): Alarm = when {
        !alarm.enabled || alarm.repeats -> alarm
        overdue(alarm, now) && (alarm.snoozedUntil ?: 0L) > now -> alarm
        clockChanged || alarm.setAt == null -> alarm.copy(setAt = now)
        overdue(alarm, now) -> alarm.copy(enabled = false, missed = true, snoozedUntil = null)
        else -> alarm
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
            skipAt = if (intent.hasExtra(EXTRA_SKIP)) intent.getLongExtra(EXTRA_SKIP, 0L) else null,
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
     * The entry that named the next alarm in an older version. Nothing sends it now: it is only
     * cleared, so no old name stays in the status bar.
     */
    private fun legacyStill(context: Context, address: String): PendingIntent = PendingIntent.getBroadcast(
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
            // A skipped ring is carried along, so the next day that keepNext sets passes it too.
            alarm.skipAt?.let { putExtra(EXTRA_SKIP, it) }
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
                    // The phone may set its clock as it starts, ahead of the boot message. An alarm
                    // missed while it was off must still count as missed then.
                    val rebooted = boot || BootStore(context).rebooted(fallback = false)
                    Alarms.rescheduleAll(context, clockChanged = !rebooted)
                    // A clock change leaves the stopwatch alone: it counts on the phone's clock.
                    Restore.timersAndStopwatch(context, afterReboot = boot)
                }
            } catch (error: Exception) {
                Log.w(TAG, "Could not put the alarms and timers back", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
