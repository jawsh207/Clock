package app.time.clock.ui.stopwatch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.StopwatchState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText

/**
 * The Stopwatch tab: the running time with hundredths, Reset, Start/Pause and Lap, and the
 * laps below, newest first, each with its own split.
 */
@Composable
fun StopwatchTab(
    state: StopwatchState,
    contentPadding: PaddingValues,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onLap: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
        SectionHeader(stringResource(R.string.stopwatch))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                TimeText.stopwatch(state.elapsedMillis),
                style = MaterialTheme.typography.displayLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onReset,
                    enabled = state.elapsedMillis > 0L || state.laps.isNotEmpty(),
                    modifier = Modifier.height(56.dp).width(104.dp),
                ) { Text(stringResource(R.string.reset)) }
                Button(
                    onClick = if (state.running) onPause else onStart,
                    modifier = Modifier.height(56.dp).width(120.dp),
                ) {
                    Text(stringResource(if (state.running) R.string.pause else R.string.start))
                }
                FilledTonalButton(
                    onClick = onLap,
                    enabled = state.running,
                    modifier = Modifier.height(56.dp).width(104.dp),
                ) { Text(stringResource(R.string.lap)) }
            }

            Spacer(Modifier.height(28.dp))
            if (state.laps.isEmpty()) {
                Text(
                    stringResource(R.string.no_laps),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            } else {
                Text(
                    stringResource(R.string.laps),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                val laps = state.laps
                laps.indices.reversed().forEach { index ->
                    val total = laps[index]
                    val split = total - (laps.getOrNull(index - 1) ?: 0L)
                    val shape = segmentShape(laps.lastIndex - index, laps.size)
                    Surface(
                        shape = shape,
                        color = MaterialTheme.colorScheme.surfaceBright,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.lap_number, index + 1),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(TimeText.stopwatch(split), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    TimeText.stopwatch(total),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(SEGMENT_GAP))
                }
                Spacer(Modifier.height(96.dp))
            }
        }
    }
}
