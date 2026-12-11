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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.alarm.Alarms
import app.time.clock.data.Alarm
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText
import kotlinx.coroutines.delay

/**
 * The Alarm tab: every alarm in one grouped card, each with its time, its days and a switch.
 * The next alarm is named above them, as the system will show it too.
 */
@Composable
fun AlarmsTab(
    alarms: List<Alarm>,
    use24: Boolean,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onAdd: () -> Unit,
) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    // Reckoned from the same clock as the label below it, so it moves on when a time passes.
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
                        shape = segmentShape(index, alarms.size),
                        onOpen = { onOpen(alarm.id) },
                        onToggle = { onToggle(alarm, it) },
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
    shape: androidx.compose.ui.graphics.Shape,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        onClick = onOpen,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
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
            }
            Switch(checked = alarm.enabled, onCheckedChange = onToggle)
        }
    }
}
