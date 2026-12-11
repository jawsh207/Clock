package app.time.clock.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.data.Timer
import app.time.clock.data.TimerStore
import kotlinx.coroutines.flow.first

private const val TAG = "Timers"

/**
 * The ends of the countdown timers, held by the system so they fire even when the app is closed.
 * Every timer has its own pending intent, and rings like an alarm on the ring screen.
 */
object Timers {

    const val ACTION_RING = "app.time.clock.action.TIMER_RING"

    const val EXTRA_TAB = "app.time.clock.extra.TAB"
    const val TAB_TIMER = "timer"

    private const val EXTRA_ID = "app.time.clock.extra.TIMER_ID"
    private const val EXTRA_LABEL = "app.time.clock.extra.TIMER_LABEL"

    /** Sets the end of [timer], which must be running. */
    fun schedule(context: Context, timer: Timer) {
        val endAt = timer.endAt ?: return
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = ring(context, timer)
        runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, operation) }
            .onFailure { Notifications.refused(context, R.string.timer_not_set, it) }
    }

    /** Removes [timer]'s pending end, and any notification it left. */
    fun cancel(context: Context, timer: Timer) {
        context.getSystemService(AlarmManager::class.java)?.cancel(ring(context, timer))
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId(timer.id)) }
    }

    /**
     * Puts the running timers back in the system alarm, after a reboot or a clock change.
     * A timer whose end passed while the phone was off is marked done.
     */
    suspend fun rescheduleAll(context: Context) {
        runCatching {
            val store = TimerStore.get(context)
            store.timers.first().forEach { timer ->
                when {
                    timer.running && timer.remaining(System.currentTimeMillis()) > 0L -> schedule(context, timer)
                    timer.running -> store.upsert(timer.copy(endAt = null, remainingMillis = 0L))
                }
            }
        }.onFailure { Log.w(TAG, "Could not read the stored timers", it) }
    }

    /** A stable notification id per timer, so one timer never replaces another's notification. */
    fun notificationId(id: Long): Int = (id % Int.MAX_VALUE).toInt()

    /** The timer in a ring intent, or in the fallback note's buttons; null for other intents. */
    fun ringingTimer(intent: Intent): Timer? {
        if (!intent.hasExtra(EXTRA_ID)) return null
        if (intent.action != ACTION_RING && !RingAlert.handles(intent.action)) return null
        return Timer(
            id = intent.getLongExtra(EXTRA_ID, 0L),
            label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
            totalMillis = 0L,
        )
    }

    /** Rings [timer] through the receiver, which posts the fallback note and opens the ring screen. */
    private fun ring(context: Context, timer: Timer): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RingReceiver::class.java)
            .setAction(ACTION_RING)
            // A different address per timer, so one timer never replaces another's end.
            .setData(Uri.parse("clock://timer/${timer.id}"))
            .putExtra(EXTRA_ID, timer.id)
            .putExtra(EXTRA_LABEL, timer.label),
        RING_FLAGS,
    )
}

/** The app's notification channels and its notifications. */
object Notifications {

    const val CHANNEL_TIMER = "timer_done"

    /** The fallback note: loud, and it opens the ring screen. */
    const val CHANNEL_RING = "ring"

    /** Notes that show at once and stay silent: the app could not set an alarm or a timer. */
    private const val CHANNEL_PROBLEMS = "problems"

    /** A fixed id for [refused]; timer ids are never negative, so they cannot clash. */
    private const val FAILED_ID = -1

    private const val LOG_TAG = "Schedule"

    /** True when the app may post a notification. */
    fun canPost(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Makes the channels. Calling it again only updates them. */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // The ring screen plays the alarm sound in a loop, so the note itself stays quiet.
        val channel = NotificationChannel(
            CHANNEL_TIMER,
            context.getString(R.string.channel_timer),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_timer_description)
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 300, 700)
        }
        manager.createNotificationChannel(channel)
        // The note for a ring that has no screen. Its sound is the phone's own alarm sound,
        // because a channel keeps one sound, and the alarm's own sound may be any file.
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RING,
                context.getString(R.string.channel_ring),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_ring_description)
                alarmSound?.let {
                    setSound(
                        it,
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                    )
                }
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 800)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROBLEMS,
                context.getString(R.string.channel_problems),
                // High, so the note shows over other apps, but silent: it has no sound to play.
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_problems_description)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    /**
     * Says the system would not take an alarm or a timer, so it will not ring: the error goes to
     * the log, and a note tells the user even when the app is closed. [title] names it in both.
     * The note makes no sound of its own.
     */
    fun refused(context: Context, @StringRes title: Int, error: Throwable) {
        Log.w(LOG_TAG, context.getString(title), error)
        if (!canPost(context)) return
        val text = context.getString(R.string.not_set_body)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_PROBLEMS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(FAILED_ID, notification) }
    }

    /** Posts "Time's up" for [id]; the timer's [label] is shown when it has one. Tapping it opens the Timer tab. */
    fun timerDone(context: Context, id: Long, label: String) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).putExtra(Timers.EXTRA_TAB, Timers.TAB_TIMER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(label.ifBlank { context.getString(R.string.timer_done_title) })
            .setContentText(context.getString(R.string.timer_done_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(Timers.notificationId(id), notification) }
    }
}
