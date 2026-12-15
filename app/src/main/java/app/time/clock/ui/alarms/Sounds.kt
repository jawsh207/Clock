package app.time.clock.ui.alarms

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One alarm sound the phone offers. A null [uri] is the phone's default alarm sound. */
data class AlarmSound(val title: String, val uri: String?)

/** Opens the phone's Sound & vibration settings, where the default alarm sound is chosen. */
fun openSoundSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** The name of the phone's default alarm sound, or null when the phone has none. */
fun defaultAlarmSoundName(context: Context): String? = runCatching {
    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: return@runCatching null
    RingtoneManager.getRingtone(context, uri)?.getTitle(context)
}.getOrNull()

/**
 * Plays one alarm sound as a preview, so the user can hear it before choosing it.
 * Starting a new preview stops the old one; [stop] is for when the picker closes.
 * The sound is played on the thread that asks for it, because a ringtone needs a Looper.
 */
class SoundPreview(private val context: Context) {

    private var ringtone: Ringtone? = null

    /** Plays [uri] once. A null [uri] plays the phone's default alarm sound. */
    fun play(uri: String?) {
        stop()
        ringtone = runCatching {
            val toPlay = uri?.let(Uri::parse)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: return@runCatching null
            RingtoneManager.getRingtone(context, toPlay)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                isLooping = false
                play()
            }
        }.getOrNull()
    }

    fun stop() {
        runCatching { ringtone?.stop() }
        ringtone = null
    }
}

/** Every alarm sound on the phone, in the order the phone lists them. */
fun alarmSounds(context: Context): List<AlarmSound> = runCatching {
    val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_ALARM) }
    val cursor = manager.cursor ?: return@runCatching emptyList()
    buildList {
        while (cursor.moveToNext()) {
            val uri = manager.getRingtoneUri(cursor.position) ?: continue
            add(AlarmSound(cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX), uri.toString()))
        }
    }
}.getOrDefault(emptyList())

/** The name of the sound at [uri], or null when the phone no longer has it. */
fun alarmSoundName(context: Context, uri: String): String? = runCatching {
    val parsed = Uri.parse(uri)
    RingtoneManager.getRingtone(context, parsed)?.getTitle(context)
}.getOrNull()

/**
 * The name to show for the sound at [uri]: its title, or the phone's default alarm sound for
 * null or a sound the phone no longer has. Read off the main thread.
 */
@Composable
fun rememberSoundName(uri: String?): String {
    val context = LocalContext.current
    var name by remember(uri) { mutableStateOf<String?>(null) }
    LaunchedEffect(uri) {
        name = withContext(Dispatchers.IO) {
            uri?.let { alarmSoundName(context, it) } ?: defaultAlarmSoundName(context)
        }
    }
    return name ?: stringResource(R.string.sound_system)
}

/**
 * The list of the phone's alarm sounds, with the default first. A tap plays a short preview and
 * picks the sound; Done closes the list. Used for an alarm's sound and for the timer sound.
 */
@Composable
fun SoundPickerDialog(selected: String?, onSelect: (String?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var defaultSound by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<AlarmSound>>(emptyList()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            defaultSound = defaultAlarmSoundName(context)
            choices = alarmSounds(context)
        }
    }
    val preview = remember { SoundPreview(context) }
    DisposableEffect(Unit) { onDispose { preview.stop() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_sound)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                SoundChoice(
                    title = stringResource(R.string.sound_system),
                    subtitle = defaultSound,
                    selected = selected == null,
                    onClick = {
                        onSelect(null)
                        preview.play(null)
                    },
                )
                choices.forEach { choice ->
                    SoundChoice(
                        title = choice.title,
                        subtitle = null,
                        selected = selected == choice.uri,
                        onClick = {
                            onSelect(choice.uri)
                            preview.play(choice.uri)
                        },
                    )
                }
                TextButton(onClick = {
                    onDismiss()
                    openSoundSettings(context)
                }) { Text(stringResource(R.string.sound_settings)) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** One sound in the picker: a radio button, its name, and the default sound's name under it. */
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
