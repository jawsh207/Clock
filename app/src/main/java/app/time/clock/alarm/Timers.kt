package app.time.clock.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
 * Every timer has its own pending intent and its own notification.
 */
object Timers {

    const val ACTION_DONE = "app.time.clock.action.TIMER_DONE"

    const val EXTRA_TAB = "app.time.clock.extra.TAB"
    const val TAB_TIMER = "timer"

    const val EXTRA_ID = "app.time.clock.extra.TIMER_ID"
    const val EXTRA_LABEL = "app.time.clock.extra.TIMER_LABEL"

    /** Sets the end of [timer], which must be running. */
    fun schedule(context: Context, timer: Timer) {
        val endAt = timer.endAt ?: return
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = done(context, timer)
        runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, operation) }
            .onFailure { Notifications.refused(context, R.string.timer_not_set, it) }
    }

    /** Removes [timer]'s pending end, and any notification it left. */
    fun cancel(context: Context, timer: Timer) {
        context.getSystemService(AlarmManager::class.java)?.cancel(done(context, timer))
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

    private fun done(context: Context, timer: Timer): PendingIntent = PendingIntent.getBroadcast(
        context,
        notificationId(timer.id),
        Intent(context, TimerReceiver::class.java)
            .setAction(ACTION_DONE)
            // A different address per timer, so one timer never replaces another's end.
            .setData(Uri.parse("clock://timer/${timer.id}"))
            .putExtra(EXTRA_ID, timer.id)
            .putExtra(EXTRA_LABEL, timer.label),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Says the timer has finished: a high-importance notification with the alarm sound. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Timers.ACTION_DONE) return
        Notifications.timerDone(
            context = context,
            id = intent.getLongExtra(Timers.EXTRA_ID, 0L),
            label = intent.getStringExtra(Timers.EXTRA_LABEL).orEmpty(),
        )
    }
}

/** The app's notification channels and its notifications. */
object Notifications {

    const val CHANNEL_TIMER = "timer"

    /** Notes that show at once and stay silent: the app could not set an alarm or a timer. */
    private const val CHANNEL_PROBLEMS = "problems"

    /** A fixed id for [refused]; timer ids are never negative, so they cannot clash. */
    private const val FAILED_ID = -1

    private const val LOG_TAG = "Schedule"

    /** Makes the channels. Calling it again only updates them. */
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val channel = NotificationChannel(
            CHANNEL_TIMER,
            context.getString(R.string.channel_timer),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_timer_description)
            setSound(
                sound,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 300, 700)
        }
        manager.createNotificationChannel(channel)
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
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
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
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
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
