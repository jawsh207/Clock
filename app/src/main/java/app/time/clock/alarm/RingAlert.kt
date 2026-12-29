package app.time.clock.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.data.Timer
import app.time.clock.data.TimerStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val TAG = "Ring"

/**
 * The note's ids. Timer ids are 0 or more, -1 is a refused alarm or timer, -2 is a ring, and
 * -3 is a ring that went quiet before it was dismissed.
 */
internal const val ALERT_ID = -2
private const val MISSED_ID = -3

/** A new ring replaces an old pending intent with the same address. */
internal val RING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

/**
 * The note that shows while a ring sounds, and the way a ring ends. The note itself is silent:
 * RingService makes the sound, because Android stops a note's own sound when the shade opens.
 */
object RingAlert {

    const val ACTION_DISMISS = "app.time.clock.action.RING_DISMISS"
    const val ACTION_SNOOZE = "app.time.clock.action.RING_SNOOZE"
    const val ACTION_ADD_MINUTE = "app.time.clock.action.RING_ADD_MINUTE"

    /** The user swiped the ring note away, which Android allows on an unlocked phone. */
    const val ACTION_SWIPED = "app.time.clock.action.RING_SWIPED"

    /** Says the ring is over, so its screen can close and stop keeping the phone awake. */
    const val ACTION_SILENCED = "app.time.clock.action.RING_SILENCED"

    /** True for the note's buttons: they carry the same alarm or timer as a ring. */
    fun handles(action: String?): Boolean =
        action == ACTION_DISMISS || action == ACTION_SNOOZE || action == ACTION_ADD_MINUTE

    /**
     * True when the phone lets this app open a full screen for a ring. Without it, Android drops
     * the full screen part of the note and shows the small card, also on a locked phone.
     */
    fun canUseFullScreen(context: Context): Boolean = runCatching {
        context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
    }.getOrDefault(false)

    /**
     * The note for the alarm or timer in [ring], or null when it holds neither. It asks for the
     * ring screen. The phone opens that screen when it is locked or its screen is off, and it
     * keeps the small card when the phone is in use. The note stays quiet, because its channel has
     * no sound and no buzz, and RingService makes the sound.
     */
    fun build(context: Context, ring: Intent): Notification? {
        val alarm = Alarms.fromIntent(ring)
        val timer = Timers.ringingTimer(ring)
        if (alarm == null && timer == null) return null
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
            // Only the buttons stop the ring: a touch on the note must never end it.
            .setOngoing(true)
            .setAutoCancel(false)
            .setDeleteIntent(button(context, ring, ACTION_SWIPED))
            .setContentIntent(open)
        // Ask for the full screen, and let the phone decide: a locked phone or a dark screen gets
        // it, and a phone in use keeps the small card. Never mark the note silent, because Android
        // 16 will not open the ring screen from a silent note. Its channel is quiet already, so it
        // makes no sound of its own.
        builder.setFullScreenIntent(open, true)
        if (alarm?.snooze == true) {
            builder.addAction(0, context.getString(R.string.snooze), button(context, ring, ACTION_SNOOZE))
        }
        if (timer != null) {
            builder.addAction(0, context.getString(R.string.plus_minute), button(context, ring, ACTION_ADD_MINUTE))
        }
        builder.addAction(0, context.getString(R.string.dismiss), button(context, ring, ACTION_DISMISS))
        return builder.build()
    }

    /**
     * Posts the note of a ring that went quiet before it was dismissed. The ring is over, so the
     * service ends and this note stays: it says the alarm was missed, and offers only Dismiss.
     */
    fun showSilenced(context: Context, ring: Intent, minutes: Int) {
        if (!Notifications.canPost(context)) return
        val note = silenced(context, ring, minutes) ?: return
        runCatching { NotificationManagerCompat.from(context).notify(MISSED_ID, note) }
    }

    /** The note of a ring that has gone quiet: no sound and no full screen, as the ring is over. */
    private fun silenced(context: Context, ring: Intent, minutes: Int): Notification? {
        val alarm = Alarms.fromIntent(ring) ?: return null
        val title = alarm.label.ifBlank { context.getString(R.string.missed_alarm) }
        val body = context.getString(R.string.ring_silenced_body, minutes)
        // The ring is over, so a tap opens the alarm list, where the missed alarm is named.
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setAction(AlarmClock.ACTION_SHOW_ALARMS),
            RING_FLAGS,
        )
        return NotificationCompat.Builder(context, Notifications.CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.dismiss), button(context, ring, ACTION_DISMISS))
            .build()
    }

    /**
     * Puts the note of [swiped] back while that ring still sounds. Without it the sound would go
     * on with no button to stop it.
     */
    fun putBack(context: Context, swiped: Intent) {
        val ring = RingService.ringing ?: return
        if (ring.data != swiped.data || !Notifications.canPost(context)) return
        val note = build(context, ring) ?: return
        runCatching { NotificationManagerCompat.from(context).notify(ALERT_ID, note) }
    }

    /** Removes the ring note, without its own sound to stop. A missed note stays. */
    fun remove(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ALERT_ID) }
    }

    /** Stops the sound and removes the ring note and any missed-alarm note. */
    fun cancel(context: Context) {
        RingService.stop(context)
        runCatching { NotificationManagerCompat.from(context).cancel(ALERT_ID) }
        runCatching { NotificationManagerCompat.from(context).cancel(MISSED_ID) }
    }

    /** Stops the ring in [ring] for good: an alarm moves to its next day, a timer is done. */
    suspend fun dismiss(context: Context, alarm: Alarm?, timer: Timer?) {
        cancel(context)
        when {
            timer != null -> {
                // The ring carries the timer's id and name only, so the saved one is marked done.
                runCatching { TimerStore.get(context).finish(timer.id) }
                    .onFailure { Log.w(TAG, "Could not mark the timer done", it) }
                Timers.cancel(context, timer)
            }

            alarm != null -> {
                val store = AlarmStore.get(context)
                val saved = store.get(alarm.id)
                when {
                    saved == null -> Unit
                    saved.repeats -> {
                        // The user has seen the ring, so it is no longer missed.
                        val seen = saved.copy(missed = false, snoozedUntil = null)
                        if (seen != saved) store.upsert(seen)
                        Alarms.schedule(context, seen)
                    }

                    else -> {
                        store.upsert(saved.copy(enabled = false, missed = false, snoozedUntil = null))
                        Alarms.cancel(context, saved)
                    }
                }
            }
        }
    }

    /** Rings [alarm] again after [minutes]. The alarm's own next time is left alone. */
    suspend fun snooze(context: Context, alarm: Alarm, minutes: Int) {
        cancel(context)
        val store = AlarmStore.get(context)
        val saved = store.get(alarm.id)
        val at = System.currentTimeMillis() + minutes * 60_000L
        // The user acted on the ring, so it is no longer missed. The snooze is saved as well, so a
        // reboot or a force stop does not lose it.
        // It is on while it still has to ring.
        if (saved != null) store.upsert(saved.copy(enabled = true, missed = false, snoozedUntil = at))
        if (saved != null && saved.repeats) Alarms.schedule(context, saved)
        // The snooze is set last, so the phone names the sooner time in the status bar.
        Alarms.snooze(context, alarm, at)
    }

    /**
     * The note's buttons: the same alarm or timer, with another action. The receiver is named,
     * because a message with no name and no filter reaches no one.
     */
    private fun button(context: Context, ring: Intent, action: String): PendingIntent {
        val intent = Intent(ring).setClass(context, RingReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(context, 0, intent, RING_FLAGS)
    }
}

/**
 * Carries the note's buttons. An alarm or a timer now goes straight to RingService, but one set
 * by an older version still rings through here, so this branch stays.
 */
class RingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // The name of the next alarm in the status bar. It must never ring.
            Alarms.ACTION_NEXT -> Unit

            Alarms.ACTION_RING, Timers.ACTION_RING -> work(context) { app -> ring(app, intent) }

            RingAlert.ACTION_SWIPED -> RingAlert.putBack(context, intent)

            RingAlert.ACTION_DISMISS -> work(context) { app ->
                RingAlert.dismiss(app, Alarms.fromIntent(intent), Timers.ringingTimer(intent))
            }

            RingAlert.ACTION_ADD_MINUTE -> {
                val finished = Timers.ringingTimer(intent) ?: return
                work(context) { app ->
                    RingAlert.cancel(app)
                    TimerActions.addMinute(app, finished.id)
                }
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
        val saved = runCatching { SettingsStore.get(context).settings.first() }.getOrDefault(Settings())
        // A repeating alarm goes back for its next day at once, so nothing later can lose it.
        Alarms.fromIntent(intent)?.let { Alarms.keepNext(context, it) }
        RingService.start(context, intent, saved)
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
