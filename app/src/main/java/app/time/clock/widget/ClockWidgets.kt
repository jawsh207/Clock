package app.time.clock.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import app.time.clock.MainActivity
import app.time.clock.R
import app.time.clock.alarm.Alarms
import app.time.clock.data.Alarm
import app.time.clock.data.AlarmStore
import app.time.clock.data.Settings
import app.time.clock.data.SettingsStore
import app.time.clock.data.TimeFormat
import app.time.clock.data.WorldClockStore
import app.time.clock.data.zoneCityName
import app.time.clock.util.TimeText
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private const val TAG = "ClockWidgets"

/**
 * The home screen widgets. Their clocks tick on their own (TextClock and AnalogClock are drawn
 * by the launcher from the phone's clock), so the app only redraws them when what they show
 * changes: an alarm, the places, the time format, the phone's time zone or language.
 *
 * Each widget is sent in a few sizes, and the launcher shows the largest that fits: a small
 * widget shows only the time, a larger one adds the date and the next alarm. The text grows to
 * fill whatever room there is, with just enough padding around it.
 */
object ClockWidgets {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    private val providers = listOf(
        DigitalClockWidget::class.java,
        AnalogClockWidget::class.java,
        NextAlarmWidget::class.java,
        WorldClockWidget::class.java,
    )

    /**
     * Redraws every placed widget shortly, once: a save often comes in a burst (every alarm at
     * an app start), and one redraw after the last is enough.
     */
    @Synchronized
    fun refreshSoon(context: Context) {
        val app = context.applicationContext
        pending?.cancel()
        pending = scope.launch {
            delay(400)
            refreshNow(app)
        }
    }

    /** Redraws every placed widget now. */
    suspend fun refreshNow(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        providers.forEach { provider ->
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, provider)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return@forEach
            runCatching { update(context, manager, provider, ids) }
                .onFailure { Log.w(TAG, "Could not update ${provider.simpleName}", it) }
        }
    }

    internal suspend fun update(context: Context, manager: AppWidgetManager, provider: Class<*>, ids: IntArray) {
        val data = WidgetData.read(context)
        val views = when (provider) {
            DigitalClockWidget::class.java -> digital(context, data)
            AnalogClockWidget::class.java -> analog(context)
            NextAlarmWidget::class.java -> nextAlarm(context, data)
            else -> world(context, data)
        }
        ids.forEach { id -> manager.updateAppWidget(id, views) }
    }

    /** What the widgets show that can change: the next alarm, the places and the time format. */
    internal data class WidgetData(
        val settings: Settings,
        val next: Alarm?,
        val nextAt: Long?,
        val places: List<String>,
    ) {
        companion object {
            suspend fun read(context: Context): WidgetData {
                val settings = runCatching { SettingsStore.get(context).settings.first() }.getOrDefault(Settings())
                val alarms = runCatching { AlarmStore.get(context).alarms.first() }.getOrDefault(emptyList())
                val now = System.currentTimeMillis()
                val next = alarms.mapNotNull { alarm -> Alarms.nextTrigger(alarm, now)?.let { alarm to it } }
                    .minByOrNull { it.second }
                val places = runCatching { WorldClockStore.get(context).zones.first() }.getOrDefault(emptyList())
                return WidgetData(settings, next?.first, next?.second, places)
            }
        }
    }

    // Digital clock

    private fun digital(context: Context, data: WidgetData): RemoteViews {
        fun sized(date: Boolean, alarm: Boolean) = RemoteViews(context.packageName, R.layout.widget_digital).apply {
            applyTimeFormat(R.id.widget_time, data.settings.timeFormat, "h:mm", "HH:mm")
            val datePattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
            setCharSequence(R.id.widget_date, "setFormat12Hour", datePattern)
            setCharSequence(R.id.widget_date, "setFormat24Hour", datePattern)
            setViewVisibility(R.id.widget_date, if (date) View.VISIBLE else View.GONE)
            val alarmText = data.nextAt?.let { alarmLine(context, it, data.next?.label, data.settings.timeFormat) }
            setViewVisibility(R.id.widget_alarm_row, if (alarm && alarmText != null) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_alarm, alarmText.orEmpty())
            setOnClickPendingIntent(android.R.id.background, openApp(context, null))
        }
        return RemoteViews(
            mapOf(
                SizeF(40f, 40f) to sized(date = false, alarm = false),
                SizeF(100f, 90f) to sized(date = true, alarm = false),
                SizeF(100f, 130f) to sized(date = true, alarm = true),
            ),
        )
    }

    // Analog clock

    private fun analog(context: Context): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_analog).apply {
            setOnClickPendingIntent(R.id.widget_root, openApp(context, null))
        }

    // Next alarm

    private fun nextAlarm(context: Context, data: WidgetData): RemoteViews {
        val at = data.nextAt
        fun sized(day: Boolean, label: Boolean) = RemoteViews(context.packageName, R.layout.widget_next_alarm).apply {
            if (at == null) {
                setTextViewText(R.id.widget_next_time, context.getString(R.string.no_alarms))
                setViewVisibility(R.id.widget_day_row, View.GONE)
                setViewVisibility(R.id.widget_label, View.GONE)
            } else {
                val calendar = Calendar.getInstance().apply { timeInMillis = at }
                val use24 = TimeText.use24Hour(context, data.settings.timeFormat)
                setTextViewText(
                    R.id.widget_next_time,
                    TimeText.clock(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), use24),
                )
                setTextViewText(R.id.widget_day, dayName(at))
                setViewVisibility(R.id.widget_day_row, if (day) View.VISIBLE else View.GONE)
                val name = data.next?.label?.trim().orEmpty()
                setTextViewText(R.id.widget_label, name)
                setViewVisibility(R.id.widget_label, if (label && name.isNotEmpty()) View.VISIBLE else View.GONE)
            }
            setOnClickPendingIntent(android.R.id.background, openApp(context, AlarmClock.ACTION_SHOW_ALARMS))
        }
        return RemoteViews(
            mapOf(
                SizeF(40f, 40f) to sized(day = false, label = false),
                SizeF(80f, 80f) to sized(day = true, label = false),
                SizeF(100f, 120f) to sized(day = true, label = true),
            ),
        )
    }

    // World clocks

    private val worldRows = listOf(
        Triple(R.id.widget_row_1, R.id.widget_city_1, R.id.widget_zone_time_1),
        Triple(R.id.widget_row_2, R.id.widget_city_2, R.id.widget_zone_time_2),
        Triple(R.id.widget_row_3, R.id.widget_city_3, R.id.widget_zone_time_3),
        Triple(R.id.widget_row_4, R.id.widget_city_4, R.id.widget_zone_time_4),
    )

    private fun world(context: Context, data: WidgetData): RemoteViews {
        fun sized(rows: Int) = RemoteViews(context.packageName, R.layout.widget_world).apply {
            val shown = data.places.take(rows)
            worldRows.forEachIndexed { index, (row, city, time) ->
                val zone = shown.getOrNull(index)
                if (zone == null) {
                    setViewVisibility(row, View.GONE)
                } else {
                    setViewVisibility(row, View.VISIBLE)
                    setTextViewText(city, zoneCityName(zone))
                    setString(time, "setTimeZone", zone)
                    applyTimeFormat(time, data.settings.timeFormat, "h:mm a", "HH:mm")
                }
            }
            setViewVisibility(R.id.widget_no_places, if (shown.isEmpty()) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(android.R.id.background, openApp(context, null))
        }
        // About 36dp a row: a taller widget shows more places, up to four.
        return RemoteViews(
            mapOf(
                SizeF(110f, 40f) to sized(1),
                SizeF(110f, 76f) to sized(2),
                SizeF(110f, 112f) to sized(3),
                SizeF(110f, 148f) to sized(4),
            ),
        )
    }

    // Shared pieces

    /** Follows the app's time format; "System" leaves the layout's own 12- and 24-hour forms. */
    private fun RemoteViews.applyTimeFormat(id: Int, format: TimeFormat, twelve: String, twentyFour: String) {
        val pattern = when (format) {
            TimeFormat.System -> return
            TimeFormat.H12 -> twelve
            TimeFormat.H24 -> twentyFour
        }
        setCharSequence(id, "setFormat12Hour", pattern)
        setCharSequence(id, "setFormat24Hour", pattern)
    }

    /** "Tue 6:30 AM · Gym": a day name rather than "tomorrow", so it is never out of date. */
    private fun alarmLine(context: Context, at: Long, label: String?, format: TimeFormat): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = at }
        val time = TimeText.clock(
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            TimeText.use24Hour(context, format),
        )
        return listOf("${dayName(at)} $time", label?.trim().orEmpty()).filter(String::isNotEmpty).joinToString(" · ")
    }

    private fun dayName(at: Long): String = Calendar.getInstance().apply { timeInMillis = at }
        .getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()).orEmpty()

    /** Opens the app, on the alarm list for [action] SHOW_ALARMS, else as it was. */
    private fun openApp(context: Context, action: String?): PendingIntent = PendingIntent.getActivity(
        context,
        if (action == null) 1 else 2,
        Intent(context, MainActivity::class.java).apply {
            if (action != null) setAction(action)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * What every clock widget does when the launcher or the phone asks: redraw. A change to the next
 * alarm, the time zone, the clock or the language reaches each widget here too.
 */
abstract class ClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        work(context) { app -> ClockWidgets.update(app, manager, javaClass, ids) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> work(context) { app -> ClockWidgets.refreshNow(app) }

            else -> super.onReceive(context, intent)
        }
    }

    private fun work(context: Context, block: suspend (Context) -> Unit) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                runBlocking { block(app) }
            } catch (error: Exception) {
                Log.w(TAG, "Could not update the widget", error)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

class DigitalClockWidget : ClockWidgetProvider()

class AnalogClockWidget : ClockWidgetProvider()

class NextAlarmWidget : ClockWidgetProvider()

class WorldClockWidget : ClockWidgetProvider()
