package app.time.clock.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.data.BootStore
import app.time.clock.data.Stopwatch
import app.time.clock.data.StopwatchStore
import app.time.clock.data.Timer
import app.time.clock.data.TimerStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "Running"

/**
 * What a timer can do, from the Timer tab, its notification, its ring or a voice request. Each
 * action saves the timer, sets or clears its end with the system, and redraws its notification,
 * so every place shows the same timer.
 */
object TimerActions {

    /** Timer ids are never reused, even when two timers start in the same millisecond. */
    @Volatile
    private var lastId = 0L

    @Synchronized
    fun nextId(): Long {
        lastId = maxOf(System.currentTimeMillis(), lastId + 1)
        return lastId
    }

    /** Starts a new timer of [totalMillis], and gives it back. */
    suspend fun start(context: Context, label: String, totalMillis: Long): Timer? {
        if (totalMillis <= 0L) return null
        val wall = System.currentTimeMillis()
        val phone = SystemClock.elapsedRealtime()
        val timer = Timer(
            id = nextId(),
            label = label.trim(),
            totalMillis = totalMillis,
            endAt = wall + totalMillis,
            endAtElapsed = phone + totalMillis,
        )
        TimerStore.get(context).upsert(timer)
        Timers.schedule(context, timer)
        return timer
    }

    suspend fun pause(context: Context, id: Long) {
        val phone = SystemClock.elapsedRealtime()
        val paused = TimerStore.get(context).update(id) { it.paused(phone) } ?: return
        Timers.cancel(context, paused)
        RunningNotes.showTimer(context, paused)
    }

    suspend fun resume(context: Context, id: Long) {
        val wall = System.currentTimeMillis()
        val phone = SystemClock.elapsedRealtime()
        val resumed = TimerStore.get(context).update(id) { it.resumed(wall, phone) } ?: return
        Timers.schedule(context, resumed)
    }

    /**
     * One more minute. A timer that is ringing stops ringing and counts down that minute, as
     * "+1 min" does on the system's clock app.
     */
    suspend fun addMinute(context: Context, id: Long) {
        val ring = RingService.ringing
        if (ring != null && Timers.ringingTimer(ring)?.id == id) RingAlert.cancel(context)
        val wall = System.currentTimeMillis()
        val phone = SystemClock.elapsedRealtime()
        val longer = TimerStore.get(context).update(id) { it.plusMinute(wall, phone) } ?: return
        if (longer.running) {
            Timers.schedule(context, longer)
        } else {
            RunningNotes.showTimer(context, longer)
        }
    }

    /** Back to the full length, paused. Its notification goes, as nothing is counting. */
    suspend fun reset(context: Context, id: Long) {
        val reset = TimerStore.get(context).update(id) { it.reset() } ?: return
        Timers.cancel(context, reset)
    }

    /**
     * Removes the timer and its notification. A done timer may still be ringing, and its
     * Dismiss must stop that sound too, as the ring screen's Dismiss does.
     */
    suspend fun delete(context: Context, timer: Timer) {
        val ring = RingService.ringing
        if (ring != null && Timers.ringingTimer(ring)?.id == timer.id) RingAlert.cancel(context)
        TimerStore.get(context).delete(timer.id)
        Timers.cancel(context, timer)
    }

    /**
     * The user swiped a paused timer's notification away: the timer is deleted, or the next
     * app start or reboot would bring it back. A timer that runs again by now is kept.
     */
    suspend fun swipedAway(context: Context, id: Long) {
        val deleted = TimerStore.get(context).deletePaused(id) ?: return
        Timers.cancel(context, deleted)
    }
}

/**
 * Puts the timers and the stopwatch back after a reboot, an app start or a clock change. After a
 * force stop Android sends the boot message only once the app is opened, so the app's own start
 * and that message can run together: they take turns, and the saved boot count says whether the
 * phone really restarted.
 */
object Restore {

    private val turn = Mutex()

    suspend fun timersAndStopwatch(context: Context, afterReboot: Boolean) = turn.withLock {
        runCatching {
            val boots = BootStore(context)
            val rebooted = boots.rebooted(fallback = afterReboot)
            Timers.rescheduleAll(context, rebooted)
            StopwatchActions.restore(context, rebooted)
            boots.markSeen()
        }.onFailure { Log.w(TAG, "Could not put the timers and the stopwatch back", it) }
        Unit
    }
}

/** What the stopwatch can do, from its tab or its notification. */
object StopwatchActions {

    suspend fun start(context: Context) = change(context) {
        it.started(System.currentTimeMillis(), SystemClock.elapsedRealtime())
    }

    suspend fun pause(context: Context) = change(context) { it.paused(SystemClock.elapsedRealtime()) }

    suspend fun lap(context: Context) = change(context) { it.lapped(SystemClock.elapsedRealtime()) }

    suspend fun reset(context: Context) = change(context) { Stopwatch() }

    /**
     * Puts a running stopwatch's notification back, after a reboot or an app start. After a
     * reboot the phone's own clock started again, so it is carried over on the wall clock. A
     * paused one keeps its time and laps in the Stopwatch tab, but its notification stays gone.
     */
    suspend fun restore(context: Context, rebooted: Boolean) {
        val store = StopwatchStore.get(context)
        val saved = if (rebooted) {
            store.update { it.afterReboot(System.currentTimeMillis(), SystemClock.elapsedRealtime()) }
        } else {
            store.stopwatch.first()
        }
        if (saved.running) RunningNotes.showStopwatch(context, saved)
    }

    private suspend fun change(context: Context, step: (Stopwatch) -> Stopwatch) {
        val saved = StopwatchStore.get(context).update(step)
        RunningNotes.showStopwatch(context, saved)
    }
}

/**
 * The notifications that show while a timer or the stopwatch counts: the time ticks on its own
 * (the launcher draws it from the phone's clock, so the app does not wake up for it), with
 * buttons to pause, resume, add a minute, lap, reset or delete. They make no sound.
 */
object RunningNotes {

    const val CHANNEL_RUNNING = "running"

    /** Below the ring and refusal ids (-1 to -3), and never a timer id (0 and up). */
    private const val STOPWATCH_ID = -10

    const val ACTION_TIMER_PAUSE = "app.time.clock.action.TIMER_PAUSE"
    const val ACTION_TIMER_RESUME = "app.time.clock.action.TIMER_RESUME"
    const val ACTION_TIMER_ADD_MINUTE = "app.time.clock.action.TIMER_ADD_MINUTE"
    const val ACTION_TIMER_RESET = "app.time.clock.action.TIMER_RESET"
    const val ACTION_TIMER_DELETE = "app.time.clock.action.TIMER_DELETE"
    const val ACTION_TIMER_SWIPED = "app.time.clock.action.TIMER_SWIPED"
    const val ACTION_STOPWATCH_PAUSE = "app.time.clock.action.STOPWATCH_PAUSE"
    const val ACTION_STOPWATCH_RESUME = "app.time.clock.action.STOPWATCH_RESUME"
    const val ACTION_STOPWATCH_LAP = "app.time.clock.action.STOPWATCH_LAP"
    const val ACTION_STOPWATCH_RESET = "app.time.clock.action.STOPWATCH_RESET"

    const val EXTRA_TIMER_ID = "app.time.clock.extra.RUNNING_TIMER_ID"

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RUNNING,
                context.getString(R.string.channel_running),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_running_description)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    /**
     * Shows [timer] while it runs or is paused part way. A timer at its full length, or one that
     * has reached 0, has no notification: its ring has its own.
     *
     * Android lets the user swipe these away. That deletes a paused timer, but a running one
     * only loses its notification and still rings, so a stray swipe never silences it.
     */
    fun showTimer(context: Context, timer: Timer) {
        val phone = SystemClock.elapsedRealtime()
        val left = timer.remaining(phone)
        val counting = timer.running && left > 0L
        if (!counting && !timer.pausedPartWay) {
            cancel(context, Timers.notificationId(timer.id))
            return
        }
        if (!Notifications.canPost(context)) return
        createChannel(context)
        val title = timer.label.ifBlank { context.getString(R.string.timer) }
        val status = context.getString(if (counting) R.string.state_running else R.string.state_paused)
        // The view counts down from the timer's end on the phone's clock, or stands still.
        val view = chronometer(context, title, base = phone + left, running = counting, countDown = true)
        val address = Timers.address(timer.id)
        val builder = base(context, timerTab(context), view, title, status)
            .setSortKey("timer-${timer.id}")
        if (counting) {
            builder.addAction(0, context.getString(R.string.pause), timerButton(context, ACTION_TIMER_PAUSE, timer.id, address))
            builder.addAction(0, context.getString(R.string.plus_minute), timerButton(context, ACTION_TIMER_ADD_MINUTE, timer.id, address))
        } else {
            builder.addAction(0, context.getString(R.string.resume), timerButton(context, ACTION_TIMER_RESUME, timer.id, address))
            builder.addAction(0, context.getString(R.string.reset), timerButton(context, ACTION_TIMER_RESET, timer.id, address))
            builder.setDeleteIntent(timerButton(context, ACTION_TIMER_SWIPED, timer.id, address))
        }
        // Android shows three buttons at most, so a paused timer has Delete in place of +1 min.
        builder.addAction(0, context.getString(R.string.delete), timerButton(context, ACTION_TIMER_DELETE, timer.id, address))
        notify(context, Timers.notificationId(timer.id), builder.build())
    }

    /** Shows the stopwatch while it runs or holds a time; a cleared stopwatch has none. */
    fun showStopwatch(context: Context, stopwatch: Stopwatch) {
        if (stopwatch.cleared) {
            cancel(context, STOPWATCH_ID)
            return
        }
        if (!Notifications.canPost(context)) return
        createChannel(context)
        val phone = SystemClock.elapsedRealtime()
        val title = context.getString(R.string.stopwatch)
        val status = if (stopwatch.laps.isEmpty()) {
            context.getString(if (stopwatch.running) R.string.state_running else R.string.state_paused)
        } else {
            context.resources.getQuantityString(R.plurals.laps_count, stopwatch.laps.size, stopwatch.laps.size)
        }
        val view = chronometer(
            context,
            title,
            base = phone - stopwatch.elapsed(phone),
            running = stopwatch.running,
            countDown = false,
        )
        val open = PendingIntent.getActivity(
            context,
            STOPWATCH_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(Timers.EXTRA_TAB, Timers.TAB_STOPWATCH)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = base(context, open, view, title, status).setSortKey("stopwatch")
        if (stopwatch.running) {
            builder.addAction(0, context.getString(R.string.pause), stopwatchButton(context, ACTION_STOPWATCH_PAUSE))
            builder.addAction(0, context.getString(R.string.lap), stopwatchButton(context, ACTION_STOPWATCH_LAP))
        } else {
            builder.addAction(0, context.getString(R.string.resume), stopwatchButton(context, ACTION_STOPWATCH_RESUME))
            builder.addAction(0, context.getString(R.string.reset), stopwatchButton(context, ACTION_STOPWATCH_RESET))
        }
        notify(context, STOPWATCH_ID, builder.build())
    }

    /** Removes a timer's notification, for example when it starts to ring. */
    fun hideTimer(context: Context, id: Long) = cancel(context, Timers.notificationId(id))

    private fun base(
        context: Context,
        open: PendingIntent,
        view: RemoteViews,
        title: String,
        status: String,
    ): NotificationCompat.Builder = NotificationCompat.Builder(context, CHANNEL_RUNNING)
        .setSmallIcon(R.drawable.ic_notification)
        // The title and status are what a phone that cannot draw the custom view shows.
        .setContentTitle(title)
        .setContentText(status)
        .setCustomContentView(view)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setContentIntent(open)

    /** The big ticking time: the launcher counts it from [base] on the phone's own clock. */
    private fun chronometer(
        context: Context,
        title: String,
        base: Long,
        running: Boolean,
        countDown: Boolean,
    ): RemoteViews = RemoteViews(context.packageName, R.layout.note_running).apply {
        setTextViewText(R.id.note_title, title)
        setChronometer(R.id.note_time, base, null, running)
        setChronometerCountDown(R.id.note_time, countDown)
    }

    private fun timerTab(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .putExtra(Timers.EXTRA_TAB, Timers.TAB_TIMER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** One button per timer and action: the timer's own address keeps them apart. */
    private fun timerButton(context: Context, action: String, id: Long, address: Uri): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, RunningReceiver::class.java)
                .setAction(action)
                .setData(address)
                .putExtra(EXTRA_TIMER_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun stopwatchButton(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, RunningReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(context: Context, id: Int, note: Notification) {
        runCatching { NotificationManagerCompat.from(context).notify(id, note) }
            .onFailure { Log.w(TAG, "Could not show the notification", it) }
    }

    private fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }
}

/** Carries the buttons of the timer and stopwatch notifications. */
class RunningReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(RunningNotes.EXTRA_TIMER_ID, -1L)
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                runBlocking {
                    when (intent.action) {
                        RunningNotes.ACTION_TIMER_PAUSE -> TimerActions.pause(app, id)
                        RunningNotes.ACTION_TIMER_RESUME -> TimerActions.resume(app, id)
                        RunningNotes.ACTION_TIMER_ADD_MINUTE -> TimerActions.addMinute(app, id)
                        RunningNotes.ACTION_TIMER_RESET -> TimerActions.reset(app, id)
                        // Only the id is needed to find the timer, its end and its notification.
                        RunningNotes.ACTION_TIMER_DELETE -> TimerActions.delete(app, Timer(id = id, totalMillis = 0L))
                        RunningNotes.ACTION_TIMER_SWIPED -> TimerActions.swipedAway(app, id)
                        RunningNotes.ACTION_STOPWATCH_PAUSE -> StopwatchActions.pause(app)
                        RunningNotes.ACTION_STOPWATCH_RESUME -> StopwatchActions.start(app)
                        RunningNotes.ACTION_STOPWATCH_LAP -> StopwatchActions.lap(app)
                        RunningNotes.ACTION_STOPWATCH_RESET -> StopwatchActions.reset(app)
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "Could not finish ${intent.action}", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
