package app.time.clock.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.Timer
import app.time.clock.data.TimerPreset
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText

private val WHEEL_ITEM = 48.dp

/** The least height the setting card has, so the buttons stay put when it counts down instead. */
private val SETTING_MIN_HEIGHT = 244.dp

/**
 * The Timer tab: three wheels to pick hours, minutes and seconds and a name for the timer.
 * Start runs it; Save keeps it in "Saved timers" to start again, such as a 7 minute "Egg"
 * timer. Every running timer has its own countdown; the ends are held by the system, so the
 * timers run on after the app is closed.
 *
 * While a timer goes, the big card counts it down in place of the wheels, and its buttons become
 * Pause (or Resume) and Clear timer.
 */
@Composable
fun TimerTab(
    timers: List<Timer>,
    presets: List<TimerPreset>,
    now: Long,
    contentPadding: PaddingValues,
    onStart: (label: String, totalMillis: Long) -> Unit,
    onSave: (label: String, totalMillis: Long) -> Unit,
    onStartPreset: (TimerPreset) -> Unit,
    onDeletePreset: (TimerPreset) -> Unit,
    onPause: (Timer) -> Unit,
    onResume: (Timer) -> Unit,
    onDelete: (Timer) -> Unit,
) {
    var hours by rememberSaveable { mutableIntStateOf(0) }
    var minutes by rememberSaveable { mutableIntStateOf(5) }
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var label by rememberSaveable { mutableStateOf("") }
    val pickedMillis = ((hours * 60L + minutes) * 60L + seconds) * 1000L
    // The timer the big card counts down: the newest one that has not finished. Starting a saved
    // timer makes it the newest, so it counts down there too.
    val active = timers.filter { it.remaining(now) > 0L }.maxByOrNull { it.id }
    val others = timers.filter { it.id != active?.id }

    Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
        SectionHeader(stringResource(R.string.timer))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Surface(
                shape = segmentShape(0, 1),
                color = MaterialTheme.colorScheme.surfaceBright,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (active == null) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Wheel(range = 24, value = hours, onChange = { hours = it })
                            WheelLabel(":")
                            Wheel(range = 60, value = minutes, onChange = { minutes = it })
                            WheelLabel(":")
                            Wheel(range = 60, value = seconds, onChange = { seconds = it })
                        }
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it },
                            placeholder = { Text(stringResource(R.string.timer_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = SETTING_MIN_HEIGHT).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            active.label.ifBlank { stringResource(R.string.timer) },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            TimeText.duration(active.remaining(now)),
                            style = MaterialTheme.typography.displayLarge,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (active == null) {
                    Button(
                        onClick = {
                            onStart(label, pickedMillis)
                            label = ""
                        },
                        enabled = pickedMillis > 0L,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(R.string.start)) }
                    OutlinedButton(
                        onClick = {
                            onSave(label, pickedMillis)
                            label = ""
                        },
                        enabled = pickedMillis > 0L,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(R.string.save_timer)) }
                } else {
                    val running = active.running
                    Button(
                        onClick = { if (running) onPause(active) else onResume(active) },
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(if (running) R.string.pause else R.string.resume)) }
                    OutlinedButton(
                        onClick = { onDelete(active) },
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(R.string.clear_timer)) }
                }
            }
        }

        if (presets.isNotEmpty()) {
            SectionHeader(stringResource(R.string.saved_timers))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                presets.forEachIndexed { index, preset ->
                    if (index > 0) Spacer(Modifier.height(SEGMENT_GAP))
                    PresetRow(
                        preset = preset,
                        shape = segmentShape(index, presets.size),
                        onStart = { onStartPreset(preset) },
                        onDelete = { onDeletePreset(preset) },
                    )
                }
            }
        }

        if (others.isNotEmpty()) {
            SectionHeader(stringResource(R.string.timers))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                others.forEachIndexed { index, timer ->
                    if (index > 0) Spacer(Modifier.height(SEGMENT_GAP))
                    TimerCard(
                        timer = timer,
                        now = now,
                        shape = segmentShape(index, others.size),
                        onPause = { onPause(timer) },
                        onResume = { onResume(timer) },
                        onDelete = { onDelete(timer) },
                    )
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

/** A saved timer: its name and length, a button to start it, and one to delete it. */
@Composable
private fun PresetRow(
    preset: TimerPreset,
    shape: Shape,
    onStart: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    preset.label.ifBlank { stringResource(R.string.timer) },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    TimeText.duration(preset.totalMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onStart) { Text(stringResource(R.string.start)) }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, stringResource(R.string.delete))
            }
        }
    }
}

/** One running timer: its name, the time left, and the buttons that fit its state. */
@Composable
private fun TimerCard(
    timer: Timer,
    now: Long,
    shape: Shape,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val left = timer.remaining(now)
    val done = left == 0L
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(
                timer.label.ifBlank { stringResource(R.string.timer) },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (done) stringResource(R.string.timer_done_title) else TimeText.duration(left),
                style = MaterialTheme.typography.headlineMedium,
                color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    done -> OutlinedButton(onClick = onDelete) {
                        Text(stringResource(R.string.dismiss))
                    }

                    timer.running -> FilledTonalButton(onClick = onPause) {
                        Text(stringResource(R.string.pause))
                    }

                    else -> Button(onClick = onResume) {
                        Text(stringResource(R.string.resume))
                    }
                }
                if (!done) {
                    OutlinedButton(onClick = onDelete) {
                        Text(stringResource(R.string.delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelLabel(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * One wheel: the number in the middle is the chosen one. Scrolling snaps to the nearest
 * number when the finger lifts.
 */
@Composable
private fun Wheel(range: Int, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = value.coerceIn(0, range - 1))
    val itemPx = with(LocalDensity.current) { WHEEL_ITEM.toPx() }

    LaunchedEffect(value) {
        if (listState.firstVisibleItemIndex != value) listState.scrollToItem(value)
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) return@LaunchedEffect
        val nearest = (listState.firstVisibleItemIndex +
            if (listState.firstVisibleItemScrollOffset > itemPx / 2f) 1 else 0).coerceIn(0, range - 1)
        if (listState.firstVisibleItemIndex != nearest || listState.firstVisibleItemScrollOffset != 0) {
            listState.animateScrollToItem(nearest)
        }
        if (nearest != value) onChange(nearest)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.height(WHEEL_ITEM * 3).width(64.dp),
        contentPadding = PaddingValues(vertical = WHEEL_ITEM),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(range) { index ->
            val selected = index == listState.firstVisibleItemIndex
            Box(Modifier.height(WHEEL_ITEM).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "%02d".format(index),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}
