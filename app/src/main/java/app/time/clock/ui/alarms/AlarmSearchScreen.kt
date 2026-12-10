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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.segmentShape
import app.time.clock.ui.theme.searchBar
import app.time.clock.util.TimeText

/** Finds alarms by label, time or day. Opens the alarm that is picked. */
@Composable
fun AlarmSearchScreen(
    alarms: List<Alarm>,
    use24: Boolean,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val results = remember(alarms, query, use24) {
        val text = query.trim()
        if (text.isEmpty()) emptyList() else alarms.filter { alarm ->
            alarm.label.contains(text, ignoreCase = true) ||
                TimeText.clock(alarm.hour, alarm.minute, use24).contains(text, ignoreCase = true) ||
                TimeText.clock(alarm.hour, alarm.minute, !use24).contains(text, ignoreCase = true) ||
                daysLabelText(alarm.days).contains(text, ignoreCase = true)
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
                        placeholder = { Text(stringResource(R.string.search_alarms)) },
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
                    results.forEachIndexed { index, alarm ->
                        val shape = segmentShape(index, results.size)
                        Surface(
                            onClick = { onOpen(alarm.id) },
                            shape = shape,
                            color = MaterialTheme.colorScheme.surfaceBright,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                                Text(
                                    TimeText.clock(alarm.hour, alarm.minute, use24),
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    alarmSubtitle(alarm),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(SEGMENT_GAP))
                    }
                }
            }
        }
    }
}

/** Matching text for the days, without Compose resources (search runs outside composition). */
private fun daysLabelText(days: Set<Int>): String {
    val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    return days.sorted().joinToString(", ") { names[it - 1] }
}
