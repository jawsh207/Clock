package app.time.clock.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.time.clock.R
import app.time.clock.alarm.RingAlert
import app.time.clock.data.Settings
import app.time.clock.data.TimeFormat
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
 * whether a ring may take over the whole screen, and whether its sound grows.
 */
@Composable
fun SettingsScreen(
    settings: Settings,
    onSnoozeMinutes: (Int) -> Unit,
    onSilenceAfterMinutes: (Int) -> Unit,
    onTimeFormat: (TimeFormat) -> Unit,
    onFullScreenAlerts: (Boolean) -> Unit,
    onCrescendo: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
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

    // The phone can also refuse full screen notes. The row below says so, and opens the phone's
    // page where the user allows them. It is read again every time this screen comes back.
    val context = LocalContext.current
    var canUseFullScreen by remember { mutableStateOf(RingAlert.canUseFullScreen(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) canUseFullScreen = RingAlert.canUseFullScreen(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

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
                        shape = segmentShape(0, 5),
                        onSelect = onSnoozeMinutes,
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    ChoiceRow(
                        title = stringResource(R.string.settings_silence),
                        selected = settings.silenceAfterMinutes,
                        options = silenceOptions,
                        shape = segmentShape(1, 5),
                        onSelect = onSilenceAfterMinutes,
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    ChoiceRow(
                        title = stringResource(R.string.settings_time_format),
                        selected = settings.timeFormat.ordinal,
                        options = formatOptions,
                        shape = segmentShape(2, 5),
                        onSelect = { value ->
                            TimeFormat.entries.getOrNull(value)?.let(onTimeFormat)
                        },
                    )
                    Spacer(Modifier.height(SEGMENT_GAP))
                    // The user chooses whether a ring may cover the whole screen.
                    ToggleRow(
                        title = stringResource(R.string.settings_full_screen),
                        subtitle = stringResource(R.string.settings_full_screen_body),
                        checked = settings.fullScreenAlerts,
                        shape = segmentShape(3, 5),
                        onCheckedChange = onFullScreenAlerts,
                    )
                    if (settings.fullScreenAlerts && !canUseFullScreen) {
                        Spacer(Modifier.height(8.dp))
                        AllowRow(onClick = { openFullScreenSetting(context) })
                    }
                    Spacer(Modifier.height(SEGMENT_GAP))
                    // A ring that starts quiet is easier to wake to than one that starts loud.
                    ToggleRow(
                        title = stringResource(R.string.settings_crescendo),
                        subtitle = stringResource(R.string.settings_crescendo_body),
                        checked = settings.crescendo,
                        shape = segmentShape(4, 5),
                        onCheckedChange = onCrescendo,
                    )
                }

                Spacer(Modifier.height(96.dp))
            }
        }
    }
}

/** The phone does not allow full screen notes yet: this row opens the page where it does. */
@Composable
private fun AllowRow(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.settings_full_screen_allow),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.settings_full_screen_allow_body),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

/** Opens the phone's page where the user allows this app to take over the screen. */
private fun openFullScreenSetting(context: Context) {
    val intent = Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        .setData(Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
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
