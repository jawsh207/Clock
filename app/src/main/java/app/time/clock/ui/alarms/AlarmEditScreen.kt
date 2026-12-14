package app.time.clock.ui.alarms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.Alarm
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import app.time.clock.util.TimeText
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Creating or changing one alarm: the time, the days it rings on, a label, and whether it
 * vibrates or can be snoozed.
 */
@Composable
fun AlarmEditScreen(
    alarms: List<Alarm>,
    alarmId: Long?,
    use24: Boolean,
    onSave: (Alarm) -> Unit,
    onDelete: (Alarm) -> Unit,
    onBack: () -> Unit,
) {
    val existing = alarms.firstOrNull { it.id == alarmId }
    val nextHour = remember { (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1) % 24 }
    val context = LocalContext.current
    // The phone's sounds are read off the main thread, so the screen opens at once.
    var defaultSound by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        defaultSound = withContext(Dispatchers.IO) { defaultAlarmSoundName(context) }
    }

    var hour by rememberSaveable { mutableIntStateOf(nextHour) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var days by rememberSaveable(stateSaver = daysSaver) { mutableStateOf(emptySet<Int>()) }
    var label by rememberSaveable { mutableStateOf("") }
    var vibrate by rememberSaveable { mutableStateOf(true) }
    var snooze by rememberSaveable { mutableStateOf(true) }
    var sound by rememberSaveable { mutableStateOf<String?>(null) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var pickSound by remember { mutableStateOf(false) }
    // The list of the phone's sounds is read off the main thread when the picker opens.
    var soundChoices by remember { mutableStateOf<List<AlarmSound>>(emptyList()) }
    LaunchedEffect(pickSound) {
        if (pickSound) soundChoices = withContext(Dispatchers.IO) { alarmSounds(context) }
    }
    // A short preview of a sound while the picker is open.
    val preview = remember { SoundPreview(context) }
    LaunchedEffect(pickSound) { if (!pickSound) preview.stop() }
    DisposableEffect(Unit) { onDispose { preview.stop() } }
    // The chosen sound's name is read off the main thread too.
    var chosenName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sound) {
        chosenName = sound?.let { withContext(Dispatchers.IO) { alarmSoundName(context, it) } }
    }
    // The saved choice may be gone from the phone; then the default sound is used.
    val soundLabel = if (sound == null) {
        defaultSound ?: stringResource(R.string.sound_system)
    } else {
        chosenName ?: stringResource(R.string.sound_system)
    }

    // Fill the fields once the alarm is known (it may still be loading after a restore).
    LaunchedEffect(existing) {
        if (loaded || existing == null) return@LaunchedEffect
        hour = existing.hour
        minute = existing.minute
        days = existing.days
        label = existing.label
        vibrate = existing.vibrate
        snooze = existing.snooze
        sound = existing.sound
        loaded = true
    }

    // The page colour, as in Contacts: Surface also sets the text colour.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // The top row: back, a title, save, and delete for an alarm that exists.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
                Text(
                    stringResource(if (existing == null) R.string.new_alarm else R.string.edit_alarm),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                if (existing != null) {
                    IconButton(onClick = { askDelete = true }) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.delete))
                    }
                }
                TextButton(onClick = {
                    onSave(
                        Alarm(
                            id = existing?.id ?: System.currentTimeMillis(),
                            hour = hour,
                            minute = minute,
                            days = days,
                            // Saving means the user wants it to ring, as in the system's clock
                            // app: an alarm that was off is turned on by the edit.
                            enabled = true,
                            label = label.trim(),
                            vibrate = vibrate,
                            snooze = snooze,
                            sound = sound,
                        ),
                    )
                }) { Text(stringResource(R.string.save)) }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                // The time, as a big round card that opens the time picker.
                Surface(
                    onClick = { pickTime = true },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            TimeText.clock(hour, minute, use24),
                            style = MaterialTheme.typography.displayLarge,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.tap_to_change),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SectionHeader(stringResource(R.string.repeat))
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Surface(
                        shape = segmentShape(0, 1),
                        color = MaterialTheme.colorScheme.surfaceBright,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Sunday first, as the Calendar numbers its days.
                            for (day in 1..7) {
                                DayToggle(
                                    initial = dayInitial(day),
                                    selected = day in days,
                                    onClick = { days = if (day in days) days - day else days + day },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = segmentShape(0, 1),
                        color = MaterialTheme.colorScheme.surfaceBright,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it },
                            placeholder = { Text(stringResource(R.string.label_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Column {
                        SoundRow(
                            title = stringResource(R.string.sound),
                            subtitle = soundLabel,
                            shape = segmentShape(0, 3),
                            onClick = { pickSound = true },
                        )
                        Spacer(Modifier.height(SEGMENT_GAP))
                        ToggleRow(
                            title = stringResource(R.string.vibrate),
                            subtitle = stringResource(R.string.vibrate_body),
                            checked = vibrate,
                            shape = segmentShape(1, 3),
                            onCheckedChange = { vibrate = it },
                        )
                        Spacer(Modifier.height(SEGMENT_GAP))
                        ToggleRow(
                            title = stringResource(R.string.snooze),
                            subtitle = stringResource(R.string.snooze_body),
                            checked = snooze,
                            shape = segmentShape(2, 3),
                            onCheckedChange = { snooze = it },
                        )
                    }
                    Spacer(Modifier.height(96.dp))
                }
            }
        }
    }

    if (pickTime) {
        val picker = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = use24)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(stringResource(R.string.time)) },
            text = { TimePicker(state = picker) },
            confirmButton = {
                TextButton(onClick = {
                    hour = picker.hour
                    minute = picker.minute
                    pickTime = false
                }) { Text(stringResource(R.string.done)) }
            },
            dismissButton = {
                TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (pickSound) {
        AlertDialog(
            onDismissRequest = { pickSound = false },
            title = { Text(stringResource(R.string.choose_sound)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    SoundChoice(
                        title = stringResource(R.string.sound_system),
                        subtitle = defaultSound,
                        selected = sound == null,
                        onClick = {
                            sound = null
                            preview.play(null)
                        },
                    )
                    soundChoices.forEach { choice ->
                        SoundChoice(
                            title = choice.title,
                            subtitle = null,
                            selected = sound == choice.uri,
                            onClick = {
                                sound = choice.uri
                                preview.play(choice.uri)
                            },
                        )
                    }
                    TextButton(onClick = {
                        pickSound = false
                        openSoundSettings(context)
                    }) { Text(stringResource(R.string.sound_settings)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickSound = false }) { Text(stringResource(R.string.done)) }
            },
        )
    }

    val deletable = existing
    if (askDelete && deletable != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.delete_alarm_title)) },
            text = { Text(stringResource(R.string.delete_alarm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    onDelete(deletable)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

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

/** A row that opens the sound picker: the name of the chosen sound on the second line. */
@Composable
private fun SoundRow(title: String, subtitle: String, shape: Shape, onClick: () -> Unit) {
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
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}

/** One row in the sound picker: a radio button, the name and an optional second line. */
@Composable
private fun SoundChoice(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One round day button: S M T W T F S, Sunday first. */
@Composable
private fun DayToggle(initial: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        // Selected items use secondaryContainer in Contacts, so a chosen day does too.
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(40.dp),
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(initial, style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun dayInitial(day: Int): String = when (day) {
    Calendar.SUNDAY -> "S"
    Calendar.MONDAY -> "M"
    Calendar.TUESDAY -> "T"
    Calendar.WEDNESDAY -> "W"
    Calendar.THURSDAY -> "T"
    Calendar.FRIDAY -> "F"
    else -> "S"
}

private val daysSaver = listSaver<Set<Int>, Int>(
    save = { it.toList() },
    restore = { it.toSet() },
)
