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
import android.net.Uri
import android.os.SystemClock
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
    const val TAB_STOPWATCH = "stopwatch"

    private const val EXTRA_ID = "app.time.clock.extra.TIMER_ID"
    private const val EXTRA_LABEL = "app.time.clock.extra.TIMER_LABEL"

    /** Sets the end of [timer], which must be running, and shows its ticking notification. */
    fun schedule(context: Context, timer: Timer) {
        val endAt = endOnPhoneClock(timer) ?: return
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = ring(context, timer)
        // The phone's own clock keeps counting while the wall clock is changed, so a countdown
        // keeps its length when the user sets the time or the time zone.
        runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endAt, operation) }
            .onSuccess { RunningNotes.showTimer(context, timer.copy(endAtElapsed = endAt)) }
            .onFailure { Notifications.refused(context, R.string.timer_not_set, it) }
    }

    /**
     * The end of [timer] on the phone's own clock. A timer saved by an older version knows only
     * its wall-clock end, so its end is worked out here.
     */
    private fun endOnPhoneClock(timer: Timer): Long? {
        timer.endAtElapsed?.let { return it }
        val end = timer.endAt ?: return null
        val left = end - System.currentTimeMillis()
        return if (left > 0L) SystemClock.elapsedRealtime() + left else null
    }

    /** Removes [timer]'s pending end, and any notification it left. */
    fun cancel(context: Context, timer: Timer) {
        val manager = context.getSystemService(AlarmManager::class.java)
        manager?.cancel(ring(context, timer))
        // A timer set by an older version still holds a receiver intent. Clear that too.
        manager?.cancel(legacyRing(context, timer))
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId(timer.id)) }
    }

    /**
     * Puts the running timers back in the system alarm, after a reboot or a clock change. The
     * phone's own clock starts again at a reboot, so after one the end is worked out from the
     * wall clock. A timer whose end passed while the phone was off is marked done.
     */
    suspend fun rescheduleAll(context: Context, afterReboot: Boolean) {
        runCatching {
            val store = TimerStore.get(context)
            val wall = System.currentTimeMillis()
            val phone = SystemClock.elapsedRealtime()
            store.timers.first().forEach { timer ->
                if (timer.endAt == null && timer.endAtElapsed == null) {
                    // A paused timer gets its notification back.
                    RunningNotes.showTimer(context, timer)
                    return@forEach
                }
                val endElapsed = timer.endAtElapsed
                val left = if (afterReboot || endElapsed == null) {
                    (timer.endAt ?: 0L) - wall
                } else {
                    endElapsed - phone
                }
                when {
                    left > 0L -> {
                        val fixed = timer.copy(endAt = wall + left, endAtElapsed = phone + left)
                        if (fixed != timer) store.upsert(fixed)
                        schedule(context, fixed)
                    }

                    else -> store.upsert(
                        timer.copy(endAt = null, endAtElapsed = null, remainingMillis = 0L),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "Could not read the stored timers", it) }
    }

    /** The address of [id]'s ring: one per timer, so one timer never replaces another's end. */
    fun address(id: Long): Uri = Uri.parse("clock://timer/$id")

    /** A stable notification id per timer, so one timer never replaces another's notification. */
    fun notificationId(id: Long): Int = (id % Int.MAX_VALUE).toInt()

    /** The timer in a ring intent, or in the fallback note's buttons; null for other intents. */
    fun ringingTimer(intent: Intent): Timer? {
        // The timer's id is its own extra, so an alarm's ring never looks like a timer's.
        if (!intent.hasExtra(EXTRA_ID)) return null
        val ring = intent.action == RingService.ACTION_RING ||
            intent.action == ACTION_RING ||
            RingAlert.handles(intent.action)
        if (!ring) return null
        return Timer(
            id = intent.getLongExtra(EXTRA_ID, 0L),
            label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
            totalMillis = 0L,
        )
    }

    /** Rings [timer] through RingService, which plays the sound and posts the note. */
    private fun ring(context: Context, timer: Timer): PendingIntent = PendingIntent.getForegroundService(
        context,
        0,
        Intent(context, RingService::class.java)
            .setAction(RingService.ACTION_RING)
            .setData(address(timer.id))
            .putExtra(EXTRA_ID, timer.id)
            .putExtra(EXTRA_LABEL, timer.label),
        RING_FLAGS,
    )

    /** The receiver intent of an older version, kept only so its timers can be cancelled. */
    private fun legacyRing(context: Context, timer: Timer): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RingReceiver::class.java)
            .setAction(ACTION_RING)
            .setData(address(timer.id)),
        RING_FLAGS,
    )
}

/** The app's notification channels and its notifications. */
object Notifications {

    const val CHANNEL_TIMER = "timer_done"

    /**
     * The note that shows while a ring sounds. The note is silent: RingService plays the sound,
     * because Android stops a note's own sound as soon as the shade opens.
     */
    const val CHANNEL_RING = "ring_alert"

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
        RunningNotes.createChannel(context)
        Upcoming.createChannel(context)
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
        // The old channel rang its own sound, and Android stops that sound when the shade opens.
        // A channel keeps its sound for good, so the note moves to a silent channel instead.
        manager.deleteNotificationChannel("ring")
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RING,
                context.getString(R.string.channel_ring),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_ring_description)
                // The sound and the buzz come from RingService, so the note stays quiet.
                setSound(null, null)
                enableVibration(false)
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
