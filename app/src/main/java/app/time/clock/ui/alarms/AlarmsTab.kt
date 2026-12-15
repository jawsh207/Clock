package app.time.clock.ui.alarms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.alarm.Alarms
import app.time.clock.data.Alarm
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.highlightCard
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText
import java.util.Calendar
import java.util.Locale

/**
 * The Alarm tab: every alarm in one grouped card, each with its time, its days and a switch.
 * The next alarm is named above them, as the system will show it too. [now] comes from the app's
 * one clock, a minute at a time. The alarm named by [highlight] is scrolled to and ringed.
 */
@Composable
fun AlarmsTab(
    alarms: List<Alarm>,
    now: Long,
    use24: Boolean,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onSkip: (Alarm, Boolean) -> Unit,
    onAdd: () -> Unit,
    highlight: Long?,
) {
    val next = alarms.mapNotNull { Alarms.nextTrigger(it, now) }.minOrNull()

    Column(
        Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState()),
    ) {
        SectionHeader(stringResource(R.string.alarms))
        if (next != null) {
            Text(
                stringResource(R.string.next_alarm_in, TimeText.rough(next - now)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 32.dp, bottom = 12.dp),
            )
        }
        if (alarms.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Alarm,
                title = stringResource(R.string.no_alarms),
                body = stringResource(R.string.no_alarms_body),
                action = {
                    Button(onClick = onAdd) { Text(stringResource(R.string.add_alarm)) }
                },
            )
        } else {
            Column(Modifier.padding(horizontal = 16.dp)) {
                alarms.forEachIndexed { index, alarm ->
                    AlarmRow(
                        alarm = alarm,
                        use24 = use24,
                        now = now,
                        shape = segmentShape(index, alarms.size),
                        highlighted = alarm.id == highlight,
                        onOpen = { onOpen(alarm.id) },
                        onToggle = { onToggle(alarm, it) },
                        onSkip = { onSkip(alarm, it) },
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                }
            }
            Spacer(Modifier.height(96.dp))
        }
    }
}

@Composable
private fun AlarmRow(
    alarm: Alarm,
    use24: Boolean,
    now: Long,
    shape: Shape,
    highlighted: Boolean,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkip: (Boolean) -> Unit,
) {
    // A repeating alarm can skip its next ring and keep the rest, as "Dismiss now" does.
    val skipping = alarm.skipAt?.takeIf { alarm.enabled && alarm.repeats && it > now }
    Surface(
        onClick = onOpen,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth().highlightCard(highlighted, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    TimeText.clock(alarm.hour, alarm.minute, use24),
                    style = MaterialTheme.typography.displaySmall,
                    color = if (alarm.enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    alarmSubtitle(alarm),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // An alarm that rang and was never dismissed says so, until the user acts on it.
                if (alarm.missed) {
                    Text(
                        stringResource(R.string.missed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (alarm.enabled && alarm.repeats) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (skipping != null) {
                            Text(
                                stringResource(R.string.skipping_day, dayName(skipping)),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            TextButton(onClick = { onSkip(false) }) { Text(stringResource(R.string.undo)) }
                        } else {
                            TextButton(
                                onClick = { onSkip(true) },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                            ) { Text(stringResource(R.string.skip_next)) }
                        }
                    }
                }
            }
            Switch(checked = alarm.enabled, onCheckedChange = onToggle)
        }
    }
}

/** The short name of the day that [time] falls on, such as "Tue". */
private fun dayName(time: Long): String =
    Calendar.getInstance().apply { timeInMillis = time }
        .getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()).orEmpty()
