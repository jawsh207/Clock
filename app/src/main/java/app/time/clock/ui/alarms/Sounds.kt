package app.time.clock.ui.alarms

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings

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
