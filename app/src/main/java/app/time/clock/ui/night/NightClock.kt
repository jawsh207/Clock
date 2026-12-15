package app.time.clock.ui.night

import android.text.format.DateFormat
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.time.clock.ui.components.SegmentClock
import app.time.clock.util.TimeText
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

/**
 * The night clock: the time in large seven-segment digits, like a bedside alarm clock, with the
 * date and the next alarm under it, on black. The digits take the theme's main colour, and the
 * unlit segments show faintly behind them. The whole block moves a little each minute, so no
 * part of the screen stays lit in one place for long.
 *
 * [now] is the wall clock; [nextAlarm] is when the next alarm rings, or null.
 */
@Composable
fun NightClock(now: Long, use24: Boolean, nextAlarm: Long?, modifier: Modifier = Modifier) {
    val calendar = remember(now) { Calendar.getInstance().apply { timeInMillis = now } }
    val hour24 = calendar.get(Calendar.HOUR_OF_DAY)
    val minute = calendar.get(Calendar.MINUTE)
    val hour = if (use24) hour24 else (hour24 % 12).let { if (it == 0) 12 else it }
    // A bedside clock leaves the first digit dark rather than showing 0 on a 12-hour face.
    val digits = if (use24) "%02d:%02d".format(Locale.ROOT, hour, minute) else "%2d:%02d".format(Locale.ROOT, hour, minute)
    val colonOn = (now / 1_000L) % 2L == 0L
    val minuteOfDay = hour24 * 60 + minute

    val lit = MaterialTheme.colorScheme.primary
    val unlit = lit.copy(alpha = 0.08f)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        // A fresh small shift each minute, within a tenth of the screen each way.
        val range = with(density) { IntOffset((maxWidth * 0.06f).roundToPx(), (maxHeight * 0.08f).roundToPx()) }
        val target = remember(minuteOfDay, range) {
            val random = Random(minuteOfDay)
            IntOffset(random.nextInt(-range.x, range.x + 1), random.nextInt(-range.y, range.y + 1))
        }
        val shift by animateIntOffsetAsState(target, tween(durationMillis = 2_000), label = "shift")
        // As wide as fits: most of the width, or less on a wide, short screen. The digits are
        // about three times as wide as they are tall.
        // On a 12-hour face, AM or PM needs room beside the digits.
        val clockWidth = minOf(maxWidth * (if (use24) 0.78f else 0.66f), maxHeight * 0.45f * 3f)

        Column(
            Modifier.align(Alignment.Center).offset { shift }.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.Top) {
                SegmentClock(
                    text = digits,
                    lit = lit,
                    unlit = unlit,
                    colonOn = colonOn,
                    description = TimeText.clock(hour24, minute, use24),
                    modifier = Modifier.width(clockWidth),
                )
                if (!use24) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (hour24 < 12) amText() else pmText(),
                        style = MaterialTheme.typography.titleLarge,
                        color = lit,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(dateText(now), style = MaterialTheme.typography.titleLarge, color = quiet)
                if (nextAlarm != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Alarm, null, Modifier.size(22.dp), tint = quiet)
                        Spacer(Modifier.width(6.dp))
                        Text(alarmText(nextAlarm, now, use24), style = MaterialTheme.typography.titleLarge, color = quiet)
                    }
                }
            }
        }
    }
}

private fun amText(): String = java.text.DateFormatSymbols.getInstance().amPmStrings[0]

private fun pmText(): String = java.text.DateFormatSymbols.getInstance().amPmStrings[1]

/** "Tue, Dec 15", in the phone's language and order. */
private fun dateText(now: Long): String {
    val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
    return DateFormat.format(pattern, now).toString()
}

/** The next alarm's time, with its day when it is not within the next day. */
private fun alarmText(at: Long, now: Long, use24: Boolean): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = at }
    val time = TimeText.clock(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), use24)
    if (at - now < 24 * 60 * 60 * 1_000L) return time
    val day = calendar.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()).orEmpty()
    return "$day $time"
}
