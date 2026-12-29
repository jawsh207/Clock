package app.time.clock.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.SettingsStore
import app.time.clock.data.TimeFormat
import app.time.clock.util.TimeText
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val TAG = "Upcoming"

/**
 * The note that shows before an alarm rings, as on the system's clock app: "Upcoming alarm,
 * Tue 7:00 AM", with "Dismiss now". A user who is up early ends tomorrow's ring there. A
 * repeating alarm skips only that one ring; an alarm that rings once is turned off.
 */
object Upcoming {

    /** How long before the ring the note shows. */
    const val LEAD_MILLIS = 2 * 60 * 60 * 1_000L

    const val CHANNEL_UPCOMING = "upcoming"

    private const val ACTION_SHOW = "app.time.clock.action.UPCOMING_SHOW"
    private const val ACTION_DISMISS = "app.time.clock.action.UPCOMING_DISMISS"
    private const val ACTION_SWIPED = "app.time.clock.action.UPCOMING_SWIPED"
    private const val EXTRA_ID = "app.time.clock.extra.UPCOMING_ID"
    private const val EXTRA_AT = "app.time.clock.extra.UPCOMING_AT"

    /** Notes of this kind are told apart by this tag, so their ids never meet a timer's. */
    private const val NOTE_TAG = "upcoming"

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_UPCOMING,
                context.getString(R.string.channel_upcoming),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_upcoming_description)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    /**
     * Sets the note for [alarm]'s ring at [at]: it shows [LEAD_MILLIS] before, or now when the
     * ring is closer than that. The time it shows need not be exact, so it does not use an exact
     * alarm, and Android may move it a few minutes to save battery.
     */
    fun arm(context: Context, alarm: Alarm, at: Long) {
        val now = System.currentTimeMillis()
        val showAt = at - LEAD_MILLIS
        if (showAt <= now) {
            // The note for an earlier ring may still be up: this one takes its place.
            show(context, alarm, at)
            return
        }
        hide(context, alarm.id)
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, showAt, showIntent(context, alarm.id)) }
            .onFailure { Log.w(TAG, "Could not set the upcoming note", it) }
    }

    /** Removes the note and its pending start, when the alarm is turned off, edited or rings. */
    fun disarm(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java)?.cancel(showIntent(context, id))
        hide(context, id)
    }

    /** Removes the note only: the ring itself has started. */
    fun hide(context: Context, id: Long) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTE_TAG, noteId(id)) }
    }

    /**
     * Ends [alarm]'s next ring before it starts. A repeating alarm keeps its later rings; an
     * alarm that rings once is turned off. Gives back what was saved, or null.
     */
    suspend fun dismissNow(context: Context, id: Long): Alarm? {
        val store = AlarmStore.get(context)
        val saved = store.get(id) ?: return null
        val at = Alarms.nextTrigger(saved) ?: return null
        val changed = if (saved.repeats) saved.copy(skipAt = at, missed = false, snoozedUntil = null)
        else saved.copy(enabled = false, missed = false, snoozedUntil = null)
        store.upsert(changed)
        // An alarm that is snoozed now has its snooze removed too: the user has said they are up.
        Alarms.cancel(context, saved)
        if (changed.enabled) Alarms.schedule(context, changed)
        hide(context, id)
        return changed
    }

    private fun show(context: Context, alarm: Alarm, at: Long) {
        if (!Notifications.canPost(context)) return
        if (at <= System.currentTimeMillis()) return
        // The user swiped this ring's note away. The alarm still rings.
        if (alarm.noteSwipedFor == at) return
        createChannel(context)
        val format = runCatching {
            runBlocking { SettingsStore.get(context).settings.first().timeFormat }
        }.getOrNull()
        val use24 = TimeText.use24Hour(context, format ?: TimeFormat.System)
        val calendar = Calendar.getInstance().apply { timeInMillis = at }
        val day = calendar.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()).orEmpty()
        val time = TimeText.clock(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), use24)
        val text = listOf("$day $time", alarm.label.trim()).filter(String::isNotEmpty).joinToString(" · ")
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setAction(AlarmClock.ACTION_SHOW_ALARMS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, UpcomingReceiver::class.java)
                .setAction(ACTION_DISMISS)
                .setData(address(alarm.id))
                .putExtra(EXTRA_ID, alarm.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val swiped = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, UpcomingReceiver::class.java)
                .setAction(ACTION_SWIPED)
                .setData(address(alarm.id))
                .putExtra(EXTRA_ID, alarm.id)
                .putExtra(EXTRA_AT, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(context, CHANNEL_UPCOMING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.upcoming_alarm))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setShowWhen(false)
            // It goes by itself when the ring starts, and the user may swipe it away.
            .setTimeoutAfter(at - System.currentTimeMillis())
            .setContentIntent(open)
            .setDeleteIntent(swiped)
            .addAction(0, context.getString(R.string.dismiss_now), dismiss)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTE_TAG, noteId(alarm.id), note) }
            .onFailure { Log.w(TAG, "Could not show the upcoming note", it) }
    }

    /** Called when the note's time comes: it shows only if the alarm still rings soon. */
    private suspend fun showWhenDue(context: Context, id: Long) {
        val saved = AlarmStore.get(context).get(id) ?: return
        val at = Alarms.nextTrigger(saved) ?: return
        // A few minutes' slack: Android may start this a little late or early.
        if (at - System.currentTimeMillis() <= LEAD_MILLIS + 10 * 60_000L) show(context, saved, at) else arm(context, saved, at)
    }

    /** Does what [intent] asks for alarm [id]: show the note, end the next ring, or keep the note away. */
    internal suspend fun handle(context: Context, intent: Intent, id: Long) {
        when (intent.action) {
            ACTION_SHOW -> showWhenDue(context, id)
            ACTION_DISMISS -> dismissNow(context, id)
            ACTION_SWIPED -> {
                val at = intent.getLongExtra(EXTRA_AT, 0L)
                AlarmStore.get(context).update(id) { it.copy(noteSwipedFor = at) }
            }
        }
    }

    internal fun idOf(intent: Intent): Long = intent.getLongExtra(EXTRA_ID, -1L)

    private fun noteId(id: Long): Int = (id % Int.MAX_VALUE).toInt()

    private fun address(id: Long): Uri = Uri.parse("clock://upcoming/$id")

    private fun showIntent(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, UpcomingReceiver::class.java)
            .setAction(ACTION_SHOW)
            .setData(address(id))
            .putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Shows the upcoming-alarm note when its time comes, and carries its "Dismiss now". */
class UpcomingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = Upcoming.idOf(intent)
        if (id < 0) return
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                runBlocking {
                    Upcoming.handle(app, intent, id)
                }
            } catch (error: Exception) {
                Log.w(TAG, "Could not finish ${intent.action}", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
