package app.time.clock.alarm

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.SettingsStore
import app.time.clock.data.Timer
import app.time.clock.data.TimerStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val TAG = "Ring"

/** The note's id. Timer ids are 0 or more, and -1 is a refused alarm or timer. */
private const val ALERT_ID = -2

/** A new ring replaces an old pending intent with the same address. */
internal val RING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

/**
 * The fallback for a ring that has no screen: a loud note, over other apps and the lock screen,
 * with Snooze and Dismiss. The ring screen cancels it when it opens, so only one rings.
 */
object RingAlert {

    const val ACTION_DISMISS = "app.time.clock.action.RING_DISMISS"
    const val ACTION_SNOOZE = "app.time.clock.action.RING_SNOOZE"

    /** True for the note's buttons: they carry the same alarm or timer as a ring. */
    fun handles(action: String?): Boolean = action == ACTION_DISMISS || action == ACTION_SNOOZE

    /** Posts the note for the alarm or timer in [ring]. Its sound stops after [silenceMinutes]. */
    fun notify(context: Context, ring: Intent, silenceMinutes: Int) {
        val alarm = Alarms.fromIntent(ring)
        val timer = Timers.ringingTimer(ring)
        if (alarm == null && timer == null) return
        if (!Notifications.canPost(context)) return
        Notifications.createChannels(context)
        val open = ringScreenIntent(context, ringScreen(context, ring))
        val label = alarm?.label?.takeIf(String::isNotBlank)
            ?: timer?.label?.takeIf(String::isNotBlank)
        val title = label
            ?: context.getString(if (alarm != null) R.string.alarm else R.string.timer_done_title)
        val body = context.getString(R.string.ring_alert_body)
        val builder = NotificationCompat.Builder(context, Notifications.CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Swiping the note away would lose the ring's own next time, so the buttons stop it.
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
        if (alarm?.snooze == true) {
            builder.addAction(0, context.getString(R.string.snooze), button(context, ring, ACTION_SNOOZE))
        }
        builder.addAction(0, context.getString(R.string.dismiss), button(context, ring, ACTION_DISMISS))
        if (silenceMinutes > 0) builder.setTimeoutAfter(silenceMinutes * 60_000L)
        val note = builder.build()
        // The note repeats its sound until it goes, like a ringing alarm.
        note.flags = note.flags or Notification.FLAG_INSISTENT
        runCatching { NotificationManagerCompat.from(context).notify(ALERT_ID, note) }
    }

    /** Removes the note, and its sound with it. */
    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ALERT_ID) }
    }

    /** Stops the ring in [ring] for good: an alarm moves to its next day, a timer is done. */
    suspend fun dismiss(context: Context, alarm: Alarm?, timer: Timer?) {
        cancel(context)
        when {
            timer != null -> {
                runCatching { TimerStore.get(context).upsert(timer.copy(endAt = null, remainingMillis = 0L)) }
                    .onFailure { Log.w(TAG, "Could not mark the timer done", it) }
                Timers.cancel(context, timer)
            }

            alarm != null -> {
                val store = AlarmStore.get(context)
                val saved = store.get(alarm.id)
                when {
                    saved == null -> Unit
                    saved.repeats -> Alarms.schedule(context, saved)
                    else -> {
                        store.upsert(saved.copy(enabled = false))
                        Alarms.cancel(context, saved)
                    }
                }
            }
        }
    }

    /** Rings [alarm] again after [minutes]. The alarm's own next time is left alone. */
    suspend fun snooze(context: Context, alarm: Alarm, minutes: Int) {
        cancel(context)
        Alarms.snooze(context, alarm, minutes)
        val saved = AlarmStore.get(context).get(alarm.id)
        if (saved != null && saved.repeats) Alarms.schedule(context, saved)
    }

    /** The note's buttons: the same ring, with another action and an address of its own. */
    private fun button(context: Context, ring: Intent, action: String): PendingIntent {
        val address = "${ring.data ?: "clock://ring"}/$action"
        val intent = Intent(ring).setAction(action).setData(Uri.parse(address))
        return PendingIntent.getBroadcast(context, 0, intent, RING_FLAGS)
    }
}

/**
 * The system's alarm and timer ends come here. It posts the note and opens the ring screen, so a
 * ring is heard even when the phone blocks the screen. The note's buttons come here too.
 */
class RingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Alarms.ACTION_RING, Timers.ACTION_RING -> work(context) { app -> ring(app, intent) }

            RingAlert.ACTION_DISMISS -> work(context) { app ->
                RingAlert.dismiss(app, Alarms.fromIntent(intent), Timers.ringingTimer(intent))
            }

            RingAlert.ACTION_SNOOZE -> {
                val ringing = Alarms.fromIntent(intent) ?: return
                work(context) { app ->
                    val minutes = SettingsStore.get(app).settings.first().snoozeMinutes
                    RingAlert.snooze(app, ringing, minutes)
                }
            }
        }
    }

    private suspend fun ring(context: Context, intent: Intent) {
        val silence = runCatching { SettingsStore.get(context).settings.first().silenceAfterMinutes }
            .getOrDefault(0)
        // The note goes first, so the ring screen can cancel it the moment it opens.
        RingAlert.notify(context, intent, silence)
        runCatching { ringScreenIntent(context, ringScreen(context, intent)).send() }
            .onFailure { Log.w(TAG, "Could not open the ring screen", it) }
    }

    /** Runs the work off the main thread, and keeps the receiver alive until it ends. */
    private fun work(context: Context, block: suspend (Context) -> Unit) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                runBlocking { block(app) }
            } catch (error: Exception) {
                Log.w(TAG, "Could not finish the ring", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
