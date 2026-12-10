package app.time.clock.ui.alarms

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.time.clock.R
import app.time.clock.data.Alarm
import java.util.Calendar

/** "Once", "Every day", "Weekdays", "Weekend" or the days themselves: "Mon, Wed, Fri". */
@Composable
fun daysLabel(days: Set<Int>): String {
    val short = LocalContext.current.resources.getStringArray(R.array.days_short)
    val weekdays = setOf(
        Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY,
    )
    return when {
        days.isEmpty() -> stringResource(R.string.once)
        days.size == 7 -> stringResource(R.string.every_day)
        days == weekdays -> stringResource(R.string.weekdays)
        days == setOf(Calendar.SUNDAY, Calendar.SATURDAY) -> stringResource(R.string.weekend)
        else -> days.sorted().joinToString(", ") { day -> short[day - 1] }
    }
}

/** The line under an alarm's time: its days, then its label. */
@Composable
fun alarmSubtitle(alarm: Alarm): String {
    val days = daysLabel(alarm.days)
    return if (alarm.label.isBlank()) days else "$days · ${alarm.label}"
}
