package app.time.clock.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.Settings
import app.time.clock.data.TimeFormat
import app.time.clock.data.VolumeButtons
import app.time.clock.data.offsetLabel
import app.time.clock.data.zoneCityName
import app.time.clock.ui.alarms.SoundPickerDialog
import app.time.clock.ui.alarms.rememberSoundName
import java.time.ZoneId
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape

/** One choice in a settings row: its value and the text that shows it. */
private data class Option(val value: Int, val text: String)

/** "1 minute", "10 minutes". */
@Composable
private fun minutesText(value: Int): String = pluralStringResource(R.plurals.minutes_count, value, value)

/**
 * Settings: how long a snooze lasts, when a ringing alarm goes quiet, how times are written,
 * whether the sound of a ring grows, what the volume buttons do, the timer's sound, and the
 * automatic home clock.
 */
@Composable
fun SettingsScreen(
    settings: Settings,
    zones: List<String>,
    onSnoozeMinutes: (Int) -> Unit,
    onSilenceAfterMinutes: (Int) -> Unit,
    onTimeFormat: (TimeFormat) -> Unit,
    onCrescendo: (Boolean) -> Unit,
    onVolumeButtons: (VolumeButtons) -> Unit,
    onTimerSound: (String?) -> Unit,
    onAutoHomeClock: (Boolean) -> Unit,
    onHomeZone: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var pickTimerSound by remember { mutableStateOf(false) }
    var pickHome by remember { mutableStateOf(false) }
    val volumeOptions = listOf(
        Option(VolumeButtons.Volume.ordinal, stringResource(R.string.volume_buttons_volume)),
        Option(VolumeButtons.Snooze.ordinal, stringResource(R.string.snooze)),
        Option(VolumeButtons.Dismiss.ordinal, stringResource(R.string.dismiss)),
    )
    val snoozeOptions = listOf(
        Option(5, minutesText(5)),
        Option(10, minutesText(10)),
        Option(15, minutesText(15)),
        Option(20, minutesText(20)),
        Option(30, minutesText(30)),
    )
    val silenceOptions = listOf(
        Option(0, stringResource(R.string.never)),
        Option(1, minutesText(1)),
        Option(5, minutesText(5)),
        Option(10, minutesText(10)),
        Option(15, minutesText(15)),
    )
    val formatOptions = listOf(
        Option(TimeFormat.System.ordinal, stringResource(R.string.format_system)),
        Option(TimeFormat.H12.ordinal, stringResource(R.string.format_12)),
        Option(TimeFormat.H24.ordinal, stringResource(R.string.format_24)),
    )

    // The page colour, as in Contacts: Surface also sets the text colour.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
                Text(
                    stringResource(R.string.settings),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                SectionHeader(stringResource(R.string.settings_general))
                Column(Modifier.padding(horizontal = 16.dp)) {
                    ChoiceRow(
                        title = stringResource(R.string.settings_snooze),
                        selected = settings.snoozeMinutes,
                        options = snoozeOptions,
                        shape = segmentShape(0, 4),
                        onSelect = onSnoozeMinutes,
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    ChoiceRow(
                        title = stringResource(R.string.settings_silence),
                        selected = settings.silenceAfterMinutes,
                        options = silenceOptions,
                        shape = segmentShape(1, 4),
                        onSelect = onSilenceAfterMinutes,
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    ChoiceRow(
                        title = stringResource(R.string.settings_time_format),
                        selected = settings.timeFormat.ordinal,
                        options = formatOptions,
                        shape = segmentShape(2, 4),
                        onSelect = { value ->
                            TimeFormat.entries.getOrNull(value)?.let(onTimeFormat)
                        },
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    // A ring that starts quiet is easier to wake to than one that starts loud.
                    ToggleRow(
                        title = stringResource(R.string.settings_crescendo),
                        subtitle = stringResource(R.string.settings_crescendo_body),
                        checked = settings.crescendo,
                        shape = segmentShape(3, 4),
                        onCheckedChange = onCrescendo,
                    )
                }

                SectionHeader(stringResource(R.string.settings_alarms_timers))
                Column(Modifier.padding(horizontal = 16.dp)) {
                    // On the ring screen only: a press there would otherwise change the volume.
                    ChoiceRow(
                        title = stringResource(R.string.settings_volume_buttons),
                        selected = settings.volumeButtons.ordinal,
                        options = volumeOptions,
                        shape = segmentShape(0, 2),
                        onSelect = { value -> VolumeButtons.entries.getOrNull(value)?.let(onVolumeButtons) },
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    LinkRow(
                        title = stringResource(R.string.settings_timer_sound),
                        subtitle = rememberSoundName(settings.timerSound),
                        shape = segmentShape(1, 2),
                        onClick = { pickTimerSound = true },
                    )
                }

                SectionHeader(stringResource(R.string.tab_clock))
                Column(Modifier.padding(horizontal = 16.dp)) {
                    // As on the system's clock app: away from home, the Clock tab adds home's time.
                    ToggleRow(
                        title = stringResource(R.string.settings_auto_home),
                        subtitle = stringResource(R.string.settings_auto_home_body),
                        checked = settings.autoHomeClock,
                        shape = segmentShape(0, 3),
                        onCheckedChange = onAutoHomeClock,
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    LinkRow(
                        title = stringResource(R.string.settings_home_zone),
                        subtitle = settings.homeZone?.let(::zoneCityName) ?: stringResource(R.string.format_system),
                        shape = segmentShape(1, 3),
                        onClick = { pickHome = true },
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    // The phone picks its screen saver in its own settings; this opens them.
                    LinkRow(
                        title = stringResource(R.string.settings_screen_saver),
                        subtitle = stringResource(R.string.settings_screen_saver_body),
                        shape = segmentShape(2, 3),
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(android.provider.Settings.ACTION_DREAM_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                }

                Spacer(Modifier.height(96.dp))
            }
        }
    }

    if (pickTimerSound) {
        SoundPickerDialog(
            selected = settings.timerSound,
            onSelect = onTimerSound,
            onDismiss = { pickTimerSound = false },
        )
    }
    if (pickHome) {
        ZonePickerDialog(
            zones = zones,
            selected = settings.homeZone,
            onPick = { zone ->
                pickHome = false
                onHomeZone(zone)
            },
            onDismiss = { pickHome = false },
        )
    }
}

/** A row that opens something to change it: the current value on the second line. */
@Composable
private fun LinkRow(title: String, subtitle: String, shape: Shape, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A searchable list of places, to pick the home time zone. */
@Composable
private fun ZonePickerDialog(
    zones: List<String>,
    selected: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(zones, query) {
        val text = query.trim()
        zones.asSequence()
            .map { it to zoneCityName(it) }
            .filter { (id, name) -> text.isEmpty() || name.contains(text, ignoreCase = true) || id.contains(text, ignoreCase = true) }
            .sortedBy { it.second }
            .take(200)
            .toList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_home_zone)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_places)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.first }) { (id, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (id == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    offsetLabel(ZoneId.of(id), System.currentTimeMillis()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** A row with a switch: the setting is on or off. */
@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    shape: Shape,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

/** A row that names its value and opens a menu to change it. */
@Composable
private fun ChoiceRow(
    title: String,
    selected: Int,
    options: List<Option>,
    shape: Shape,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.value == selected }?.text ?: ""
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Box {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Surface(
                    onClick = { open = true },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Row(
                        Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(shown, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Rounded.ArrowDropDown, null)
                    }
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.text) },
                        onClick = {
                            open = false
                            onSelect(option.value)
                        },
                    )
                }
            }
        }
    }
}
