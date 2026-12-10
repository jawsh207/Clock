package app.time.clock.util

import android.content.Context
import android.text.format.DateFormat
import app.time.clock.data.TimeFormat
import java.util.Calendar

/** How times and lengths of time are written. */
object TimeText {

    /** True when the clock should show 24-hour times. */
    fun use24Hour(context: Context, format: TimeFormat): Boolean = when (format) {
        TimeFormat.System -> DateFormat.is24HourFormat(context)
        TimeFormat.H24 -> true
        TimeFormat.H12 -> false
    }

    /** "07:30" or "7:30 AM". */
    fun clock(hour: Int, minute: Int, use24: Boolean): String =
        if (use24) {
            "%02d:%02d".format(hour, minute)
        } else {
            val shown = if (hour % 12 == 0) 12 else hour % 12
            "%d:%02d %s".format(shown, minute, if (hour < 12) "AM" else "PM")
        }

    /** "00:05:00" for a length of time, with hours only when there are some. */
    fun duration(millis: Long): String {
        val total = (millis.coerceAtLeast(0) + 500) / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    }

    /** "01:23.45" for a stopwatch: hundredths of a second when under an hour. */
    fun stopwatch(millis: Long): String {
        val total = millis.coerceAtLeast(0)
        val hours = total / 3_600_000
        val minutes = (total % 3_600_000) / 60_000
        val seconds = (total % 60_000) / 1000
        val hundredths = (total % 1000) / 10
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d.%02d".format(minutes, seconds, hundredths)
    }

    /** "7 hr 30 min", "12 min", "40 sec" — the rough length of a stretch of time. */
    fun rough(millis: Long): String {
        val minutes = (millis.coerceAtLeast(0) + 59_999) / 60_000
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours > 0 && rest > 0 -> "$hours hr $rest min"
            hours > 0 -> "$hours hr"
            minutes > 0 -> "$minutes min"
            else -> "less than a minute"
        }
    }

    /** The next time [hour]:[minute] happens after [now], in every-day form. */
    fun nextOnDay(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= now) calendar.add(Calendar.DAY_OF_YEAR, 1)
        return calendar.timeInMillis
    }
}
