package app.time.clock.ui.alarms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.data.Timer
import app.time.clock.data.TimerPreset
import app.time.clock.ui.Landing
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.segmentShape
import app.time.clock.ui.theme.searchBar
import app.time.clock.util.TimeText

/** How a timer reads in the results. */
private enum class TimerState { Running, Paused, Done, Saved }

/** One result: an alarm, or a timer that is set or saved. */
private sealed interface Found {
    data class OfAlarm(val alarm: Alarm) : Found
    /** A timer, with the tab and card that show it. */
    data class OfTimer(
        val label: String,
        val totalMillis: Long,
        val state: TimerState,
        val landing: Landing,
    ) : Found
}

/**
 * Finds alarms by label, time or day, and timers by name or length. A picked result opens its tab
 * and shows the item there. Each result says what the item is doing: an alarm is on or off, and a
 * timer runs, is paused or done, or is only a saved one.
 */
@Composable
fun SearchScreen(
    alarms: List<Alarm>,
    timers: List<Timer>,
    presets: List<TimerPreset>,
    use24: Boolean,
    onBack: () -> Unit,
    onLand: (Landing) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val results = remember(alarms, timers, presets, query, use24) {
        val text = query.trim()
        if (text.isEmpty()) emptyList() else {
            val foundAlarms = alarms.filter { alarm ->
                alarm.label.contains(text, ignoreCase = true) ||
                    TimeText.clock(alarm.hour, alarm.minute, use24).contains(text, ignoreCase = true) ||
                    TimeText.clock(alarm.hour, alarm.minute, !use24).contains(text, ignoreCase = true) ||
                    daysLabelText(alarm.days).contains(text, ignoreCase = true)
            }.map { Found.OfAlarm(it) }
            val foundTimers = timers.filter { matches(it.label, it.totalMillis, text) }.map { timer ->
                Found.OfTimer(
                    label = timer.label,
                    totalMillis = timer.totalMillis,
                    state = when {
                        timer.running -> TimerState.Running
                        timer.remainingMillis == 0L -> TimerState.Done
                        else -> TimerState.Paused
                    },
                    landing = Landing.OnTimer(timer.id),
                )
            }
            val foundPresets = presets.filter { matches(it.label, it.totalMillis, text) }.map { preset ->
                Found.OfTimer(preset.label, preset.totalMillis, TimerState.Saved, Landing.OnPreset(preset))
            }
            foundAlarms + foundTimers + foundPresets
        }
    }

    // The page colour, as in Contacts: Surface also sets the text colour.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            // The search pill, as on the Contacts search screen: the same colour role and shape.
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.searchBar,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                    .height(56.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.padding(start = 4.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.padding(end = 4.dp)) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.clear_search))
                        }
                    }
                }
            }

            when {
                query.isBlank() -> Unit
                results.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.no_results),
                    body = stringResource(R.string.no_results_body),
                )
                else -> Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                ) {
                    results.forEachIndexed { index, found ->
                        ResultRow(
                            found = found,
                            use24 = use24,
                            shape = segmentShape(index, results.size),
                            onClick = {
                                when (found) {
                                    is Found.OfAlarm -> onLand(Landing.OnAlarm(found.alarm.id))
                                    is Found.OfTimer -> onLand(found.landing)
                                }
                            },
                        )
                        Spacer(Modifier.height(SEGMENT_GAP))
                    }
                }
            }
        }
    }
}

/**
 * One result as a card: an alarm shows its time large, a timer shows its name and length, and
 * both name their state at the end of the row.
 */
@Composable
private fun ResultRow(found: Found, use24: Boolean, shape: Shape, onClick: () -> Unit) {
    val state = when (found) {
        is Found.OfAlarm -> stringResource(
            if (found.alarm.enabled) R.string.state_on else R.string.state_off,
        )
        is Found.OfTimer -> stringResource(
            when (found.state) {
                TimerState.Running -> R.string.state_running
                TimerState.Paused -> R.string.state_paused
                TimerState.Done -> R.string.timer_done_title
                TimerState.Saved -> R.string.state_saved
            },
        )
    }
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                when (found) {
                    is Found.OfAlarm -> {
                        Text(
                            TimeText.clock(found.alarm.hour, found.alarm.minute, use24),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            alarmSubtitle(found.alarm),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is Found.OfTimer -> {
                        Text(
                            found.label.ifBlank { stringResource(R.string.timer) },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            TimeText.duration(found.totalMillis),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                state,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** True when a timer's name or its length matches the text. */
private fun matches(label: String, totalMillis: Long, text: String): Boolean =
    label.contains(text, ignoreCase = true) ||
        TimeText.duration(totalMillis).contains(text, ignoreCase = true)

/** Matching text for the days, without Compose resources (search runs outside composition). */
private fun daysLabelText(days: Set<Int>): String {
    val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    return days.sorted().joinToString(", ") { names[it - 1] }
}
