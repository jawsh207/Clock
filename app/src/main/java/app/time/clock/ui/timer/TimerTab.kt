package app.time.clock.ui.timer

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassBottom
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
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.highlightCard
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText

private val WHEEL_ITEM = 48.dp

/**
 * The Timer tab: the timers that are set, and the saved timers to start again.
 *
 * The wheels that set a new timer show only while [editorOpen]: the app's "+" button opens them,
 * and Start or Save closes them. Each running timer shows as a large card with its countdown, and
 * a timer that is paused or done keeps a small card. Every running timer's end is held by the
 * system, so the timers run on after the app is closed. The timer or saved timer named by
 * [highlightTimer] or [highlightPreset] is scrolled to and ringed.
 */
@Composable
fun TimerTab(
    timers: List<Timer>,
    presets: List<TimerPreset>,
    now: Long,
    contentPadding: PaddingValues,
    editorOpen: Boolean,
    onEditorOpen: (Boolean) -> Unit,
    onStart: (label: String, totalMillis: Long) -> Unit,
    onSave: (label: String, totalMillis: Long) -> Unit,
    onStartPreset: (TimerPreset) -> Unit,
    onDeletePreset: (TimerPreset) -> Unit,
    onPause: (Timer) -> Unit,
    onResume: (Timer) -> Unit,
    onAddMinute: (Timer) -> Unit,
    onReset: (Timer) -> Unit,
    onDelete: (Timer) -> Unit,
    highlightTimer: Long?,
    highlightPreset: TimerPreset?,
) {
    var hours by rememberSaveable { mutableIntStateOf(0) }
    var minutes by rememberSaveable { mutableIntStateOf(5) }
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var label by rememberSaveable { mutableStateOf("") }
    val pickedMillis = ((hours * 60L + minutes) * 60L + seconds) * 1000L

    Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
        if (editorOpen) {
            SectionHeader(stringResource(R.string.timer))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Surface(
                    shape = segmentShape(0, 1),
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier.fillMaxWidth(),
                ) {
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
                }

                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            onStart(label, pickedMillis)
                            label = ""
                            onEditorOpen(false)
                        },
                        enabled = pickedMillis > 0L,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(R.string.start)) }
                    OutlinedButton(
                        onClick = {
                            onSave(label, pickedMillis)
                            label = ""
                            onEditorOpen(false)
                        },
                        enabled = pickedMillis > 0L,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text(stringResource(R.string.save_timer)) }
                }
            }
        } else if (timers.isEmpty() && presets.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.HourglassBottom,
                title = stringResource(R.string.no_timers),
                body = stringResource(R.string.no_timers_body),
            )
        }

        if (presets.isNotEmpty()) {
            SectionHeader(stringResource(R.string.saved_timers))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                presets.forEachIndexed { index, preset ->
                    if (index > 0) Spacer(Modifier.height(SEGMENT_GAP))
                    PresetRow(
                        preset = preset,
                        shape = segmentShape(index, presets.size),
                        highlighted = preset == highlightPreset,
                        onStart = {
                            onStartPreset(preset)
                            onEditorOpen(false)
                        },
                        onDelete = { onDeletePreset(preset) },
                    )
                }
            }
        }

        if (timers.isNotEmpty()) {
            SectionHeader(stringResource(R.string.timers))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                timers.forEachIndexed { index, timer ->
                    if (index > 0) Spacer(Modifier.height(SEGMENT_GAP))
                    TimerCard(
                        timer = timer,
                        now = now,
                        shape = segmentShape(index, timers.size),
                        highlighted = timer.id == highlightTimer,
                        onPause = { onPause(timer) },
                        onResume = { onResume(timer) },
                        onAddMinute = { onAddMinute(timer) },
                        onReset = { onReset(timer) },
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
    highlighted: Boolean,
    onStart: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth().highlightCard(highlighted, shape),
    ) {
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

/**
 * One timer: its name, the time left, and the buttons that fit its state. While it runs the card
 * grows, and the countdown takes the room the wheels use.
 */
@Composable
private fun TimerCard(
    timer: Timer,
    now: Long,
    shape: Shape,
    highlighted: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAddMinute: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
) {
    val left = timer.remaining(now)
    val done = left == 0L
    val big = timer.running && !done
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth().animateContentSize().highlightCard(highlighted, shape),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (big) 24.dp else 16.dp)) {
            Text(timer.label.ifBlank { stringResource(R.string.timer) }, style = MaterialTheme.typography.titleMedium)
            Text(
                if (done) stringResource(R.string.timer_done_title) else TimeText.duration(left),
                style = if (big) MaterialTheme.typography.displayLarge else MaterialTheme.typography.headlineMedium,
                color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    done -> Button(onClick = onDelete) {
                        Text(stringResource(R.string.dismiss))
                    }

                    timer.running -> FilledTonalButton(onClick = onPause) {
                        Text(stringResource(R.string.pause))
                    }

                    else -> Button(onClick = onResume) {
                        Text(stringResource(R.string.resume))
                    }
                }
                // As on the system's clock app: one more minute, also for a timer that is done.
                OutlinedButton(onClick = onAddMinute) {
                    Text(stringResource(R.string.plus_minute))
                }
                // A paused timer that has counted part way can go back to its full length.
                if (!done && !timer.running && left < timer.totalMillis) {
                    OutlinedButton(onClick = onReset) {
                        Text(stringResource(R.string.reset))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!done) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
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
