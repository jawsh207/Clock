package app.time.clock.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.time.clock.widget.ClockWidgets
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private const val STORE = "clock"

/**
 * The app's saved data. It lives on the phone's storage that can be read before the first unlock,
 * so an alarm or a timer still rings after a reboot. What the older version saved is copied here
 * once, and only when the copy is whole: a half copy must never replace real alarms and timers.
 */
private object ClockData {

    @Volatile
    private var store: DataStore<Preferences>? = null

    fun get(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
        store ?: create(context).also { store = it }
    }

    private fun create(context: Context): DataStore<Preferences> {
        moveToDeviceStorage(context)
        return PreferenceDataStoreFactory.create(
            // A damaged file must not stop the app from opening. It starts empty, and the log says so.
            corruptionHandler = ReplaceFileCorruptionHandler { error ->
                Log.w("ClockData", "The saved data was damaged, so it starts empty", error)
                emptyPreferences()
            },
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { dataFile(context, device = true) },
        )
    }

    /**
     * Copies what the older version saved, so no alarm and no timer is lost by the move. A marker
     * says the move is done, so it runs once. A locked phone cannot read the old file yet, and
     * then no marker is written: the next start tries again.
     */
    private fun moveToDeviceStorage(context: Context) {
        val marker = markerFile(context)
        if (marker.exists()) return
        val source = dataFile(context, device = false)
        val target = dataFile(context, device = true)
        // The two storages could not be told apart. Leave the file alone, and try again later.
        if (source.absolutePath == target.absolutePath) return
        if (source.exists()) {
            // A device copy that is already newer than the old one is the one in use. Copying the
            // old file over it would throw away what the user has done since.
            val newer = target.exists() && target.lastModified() >= source.lastModified()
            if (!newer) {
                val copied = runCatching { copyWhole(source, target) }.getOrDefault(false)
                if (!copied) return
            }
        }
        // No old file means a fresh start, and the device copy is the one to keep.
        runCatching {
            marker.parentFile?.mkdirs()
            marker.createNewFile()
        }
    }

    /**
     * Copies [source] to [target] in one step: the file is written beside it, checked against the
     * original, and only then renamed. A partial copy never takes the target's place.
     */
    private fun copyWhole(source: File, target: File): Boolean {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        runCatching { temp.delete() }
        source.copyTo(temp, overwrite = true)
        val same = source.length() == temp.length() &&
            runCatching { source.readBytes().contentEquals(temp.readBytes()) }.getOrDefault(false)
        if (!same) {
            runCatching { temp.delete() }
            return false
        }
        val renamed = temp.renameTo(target)
        if (!renamed) runCatching { temp.delete() }
        return renamed
    }

    /** The saved file, on the storage the phone reads at once or only after the first unlock. */
    private fun dataFile(context: Context, device: Boolean): File {
        val deviceDir = context.createDeviceProtectedStorageContext().filesDir
        val files = when {
            device -> deviceDir
            // Before the first unlock the phone hands out the device storage. The old file sits
            // on the same path in the credential storage, which Android keeps in its own root.
            context.isDeviceProtectedStorage ->
                File(deviceDir.absolutePath.replace("/user_de/", "/user/"))

            else -> context.filesDir
        }
        return File(File(files, "datastore"), "$STORE.preferences_pb")
    }

    /** Says the move is done. It is only written after a whole copy, or on a fresh start. */
    private fun markerFile(context: Context): File {
        val base = context.createDeviceProtectedStorageContext()
        return File(File(base.filesDir, "datastore"), "$STORE.moved")
    }

    /** True when the saved data is already where the phone reads it before the first unlock. */
    fun moved(context: Context): Boolean = runCatching { markerFile(context).exists() }.getOrDefault(false)
}

/**
 * True when the saved data is already where the phone reads it before the first unlock. A phone
 * that has just been updated says false until the app starts once.
 */
internal fun dataMoved(context: Context): Boolean = ClockData.moved(context)

/** The app's preferences, on the storage the phone can read before the first unlock. */
private val Context.clockData: DataStore<Preferences> get() = ClockData.get(this)

/** The alarms, as one JSON list in the app's preferences. */
class AlarmStore private constructor(private val context: Context) {

    private val key = stringPreferencesKey("alarms")

    // The stored text is read and decoded off the main thread.
    val alarms: Flow<List<Alarm>> = context.clockData.data
        .map { preferences -> decodeAlarms(preferences[key]) }
        .flowOn(Dispatchers.IO)

    suspend fun get(id: Long): Alarm? = decodeAlarms(context.clockData.data.first()[key]).firstOrNull { it.id == id }

    suspend fun upsert(alarm: Alarm) {
        context.clockData.edit { preferences ->
            val list = decodeAlarms(preferences[key]).toMutableList()
            val index = list.indexOfFirst { it.id == alarm.id }
            if (index >= 0) list[index] = alarm else list.add(alarm)
            preferences[key] = encodeAlarms(list.sortedWith(compareBy({ it.hour }, { it.minute })))
        }
        // The widgets name the next alarm.
        ClockWidgets.refreshSoon(context)
    }

    /**
     * Changes alarm [id] in one step, so it never undoes another change to the alarm, and never
     * brings a deleted one back. Gives back the saved alarm, or null when it is gone.
     */
    suspend fun update(id: Long, change: (Alarm) -> Alarm): Alarm? {
        var before: Alarm? = null
        var saved: Alarm? = null
        context.clockData.edit { preferences ->
            val list = decodeAlarms(preferences[key])
            before = list.firstOrNull { it.id == id }
            saved = before?.let(change)
            val changed = saved
            if (changed != null && changed != before) {
                preferences[key] = encodeAlarms(list.map { if (it.id == id) changed else it })
            }
        }
        if (saved != before) ClockWidgets.refreshSoon(context)
        return saved
    }

    suspend fun delete(id: Long) {
        context.clockData.edit { preferences ->
            preferences[key] = encodeAlarms(decodeAlarms(preferences[key]).filterNot { it.id == id })
        }
        ClockWidgets.refreshSoon(context)
    }

    companion object {
        @Volatile
        private var instance: AlarmStore? = null

        fun get(context: Context): AlarmStore =
            instance ?: synchronized(this) {
                instance ?: AlarmStore(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * Which start of the phone the saved timers and stopwatch belong to. The phone's own clock starts
 * again at each reboot, so times saved before one must not be read against it.
 */
class BootStore(private val context: Context) {

    private val key = intPreferencesKey("boot_count")

    /** The phone's count of its own starts, or null when it does not say. */
    private fun current(): Int? = runCatching {
        android.provider.Settings.Global.getInt(
            context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
        )
    }.getOrNull()

    /** True when the phone restarted since [markSeen]; [fallback] when that is not known. */
    suspend fun rebooted(fallback: Boolean): Boolean {
        val saved = context.clockData.data.first()[key] ?: return fallback
        val now = current() ?: return fallback
        return saved != now
    }

    /** Call it once the saved times are right for this start of the phone. */
    suspend fun markSeen() {
        val now = current() ?: return
        context.clockData.edit { it[key] = now }
    }
}

/** The countdown timers, as one JSON list in the app's preferences. */
class TimerStore private constructor(private val context: Context) {

    private val key = stringPreferencesKey("timers")
    private val presetKey = stringPreferencesKey("timer_presets")

    val timers: Flow<List<Timer>> = context.clockData.data
        .map { preferences -> decodeTimers(preferences[key]) }
        .flowOn(Dispatchers.IO)

    val presets: Flow<List<TimerPreset>> = context.clockData.data
        .map { preferences -> decodePresets(preferences[presetKey]) }
        .flowOn(Dispatchers.IO)

    suspend fun upsert(timer: Timer) {
        context.clockData.edit { preferences ->
            val list = decodeTimers(preferences[key]).toMutableList()
            val index = list.indexOfFirst { it.id == timer.id }
            if (index >= 0) list[index] = timer else list.add(timer)
            preferences[key] = encodeTimers(list)
        }
    }

    suspend fun delete(id: Long) {
        context.clockData.edit { preferences ->
            preferences[key] = encodeTimers(decodeTimers(preferences[key]).filterNot { it.id == id })
        }
    }

    /**
     * Deletes timer [id] only if it is paused part way, in one step, so a timer that was just
     * resumed is never lost. Gives back the deleted timer, or null when it was left alone.
     */
    suspend fun deletePaused(id: Long): Timer? {
        var deleted: Timer? = null
        context.clockData.edit { preferences ->
            val list = decodeTimers(preferences[key])
            val timer = list.firstOrNull { it.id == id && it.pausedPartWay } ?: return@edit
            deleted = timer
            preferences[key] = encodeTimers(list - timer)
        }
        return deleted
    }

    /**
     * Changes timer [id] in one step, so two quick taps never undo each other. [change] gives the
     * new timer, or null to leave it as it is. Gives back the saved timer, or null.
     */
    suspend fun update(id: Long, change: (Timer) -> Timer?): Timer? {
        var saved: Timer? = null
        context.clockData.edit { preferences ->
            val list = decodeTimers(preferences[key])
            val index = list.indexOfFirst { it.id == id }
            if (index < 0) return@edit
            val changed = change(list[index]) ?: return@edit
            saved = changed
            preferences[key] = encodeTimers(list.toMutableList().also { it[index] = changed })
        }
        return saved
    }

    /**
     * Marks [id] as done, so its card says "Time's up". The name and the length stay, so the
     * timer is still the one the user set.
     */
    suspend fun finish(id: Long) {
        context.clockData.edit { preferences ->
            val list = decodeTimers(preferences[key]).map { timer ->
                if (timer.id == id) {
                    timer.copy(endAt = null, endAtElapsed = null, remainingMillis = 0L)
                } else {
                    timer
                }
            }
            preferences[key] = encodeTimers(list)
        }
    }

    /** Saves a timer to start again later. The same name and length replaces the old one. */
    suspend fun upsertPreset(preset: TimerPreset) {
        context.clockData.edit { preferences ->
            val list = decodePresets(preferences[presetKey])
                .filterNot { it.label == preset.label && it.totalMillis == preset.totalMillis }
                .toMutableList()
            list.add(preset)
            preferences[presetKey] = encodePresets(list)
        }
    }

    suspend fun deletePreset(label: String, totalMillis: Long) {
        context.clockData.edit { preferences ->
            preferences[presetKey] = encodePresets(
                decodePresets(preferences[presetKey])
                    .filterNot { it.label == label && it.totalMillis == totalMillis },
            )
        }
    }

    companion object {
        @Volatile
        private var instance: TimerStore? = null

        fun get(context: Context): TimerStore =
            instance ?: synchronized(this) {
                instance ?: TimerStore(context.applicationContext).also { instance = it }
            }
    }
}

/** The stopwatch, so it keeps going with the app closed and its notification's buttons work. */
class StopwatchStore private constructor(private val context: Context) {

    private val key = stringPreferencesKey("stopwatch")

    val stopwatch: Flow<Stopwatch> = context.clockData.data
        .map { preferences -> decodeStopwatch(preferences[key]) }
        .flowOn(Dispatchers.IO)

    /** Changes the saved stopwatch in one step, and gives back what was saved. */
    suspend fun update(change: (Stopwatch) -> Stopwatch): Stopwatch {
        var saved = Stopwatch()
        context.clockData.edit { preferences ->
            saved = change(decodeStopwatch(preferences[key]))
            preferences[key] = saved.toJson()
        }
        return saved
    }

    companion object {
        @Volatile
        private var instance: StopwatchStore? = null

        fun get(context: Context): StopwatchStore =
            instance ?: synchronized(this) {
                instance ?: StopwatchStore(context.applicationContext).also { instance = it }
            }
    }
}

/** The places on the world clock, as zone ids from the phone's own time zone database. */
class WorldClockStore private constructor(private val context: Context) {

    private val key = stringPreferencesKey("world_clock")

    /**
     * The user's list, or the default places until the user changes it. Ids that a time zone
     * update removed are dropped, so they cannot block the same place from being added again.
     */
    val zones: Flow<List<String>> = context.clockData.data
        .map { preferences -> knownZones(decodeZones(preferences[key]) ?: defaultZones()) }
        .flowOn(Dispatchers.IO)

    suspend fun add(zone: String) {
        context.clockData.edit { preferences ->
            val list = knownZones(decodeZones(preferences[key]) ?: defaultZones())
            if (zone !in list) preferences[key] = encodeZones(list + zone)
        }
        // The world clocks widget shows the first places.
        ClockWidgets.refreshSoon(context)
    }

    suspend fun remove(zone: String) {
        context.clockData.edit { preferences ->
            val list = knownZones(decodeZones(preferences[key]) ?: defaultZones())
            preferences[key] = encodeZones(list - zone)
        }
        ClockWidgets.refreshSoon(context)
    }

    companion object {
        @Volatile
        private var instance: WorldClockStore? = null

        fun get(context: Context): WorldClockStore =
            instance ?: synchronized(this) {
                instance ?: WorldClockStore(context.applicationContext).also { instance = it }
            }
    }
}

/** How the clock behaves: snooze length, when ringing goes quiet, and how times are written. */
data class Settings(
    val snoozeMinutes: Int = 10,
    /** Seconds are not used; 0 means the ringing never goes quiet. */
    val silenceAfterMinutes: Int = 5,
    val timeFormat: TimeFormat = TimeFormat.System,
    /** True when a ring starts quiet and grows to full volume over half a minute. */
    val crescendo: Boolean = true,
    /** The sound a finished timer plays, as a content address. Null uses the alarm default. */
    val timerSound: String? = null,
    /** What the volume buttons do while an alarm rings on the ring screen. */
    val volumeButtons: VolumeButtons = VolumeButtons.Volume,
    /** True when the Clock tab adds the home time while the phone is in another time zone. */
    val autoHomeClock: Boolean = true,
    /** The home time zone. Null until the app first starts, which saves the phone's zone. */
    val homeZone: String? = null,
)

enum class TimeFormat { System, H12, H24 }

/** What the volume buttons do on a ringing alarm: change the volume, as before, or end the ring. */
enum class VolumeButtons { Volume, Snooze, Dismiss }

class SettingsStore private constructor(private val context: Context) {

    private val snoozeKey = intPreferencesKey("snooze_minutes")
    private val silenceKey = intPreferencesKey("silence_after_minutes")
    private val formatKey = stringPreferencesKey("time_format")
    private val crescendoKey = booleanPreferencesKey("crescendo")
    private val timerSoundKey = stringPreferencesKey("timer_sound")
    private val volumeKey = stringPreferencesKey("volume_buttons")
    private val autoHomeKey = booleanPreferencesKey("auto_home_clock")
    private val homeZoneKey = stringPreferencesKey("home_zone")

    val settings: Flow<Settings> = context.clockData.data
        .map { preferences ->
            Settings(
                snoozeMinutes = preferences[snoozeKey] ?: 10,
                silenceAfterMinutes = preferences[silenceKey] ?: 5,
                timeFormat = preferences[formatKey]?.let { name -> TimeFormat.entries.firstOrNull { it.name == name } }
                    ?: TimeFormat.System,
                crescendo = preferences[crescendoKey] ?: true,
                timerSound = preferences[timerSoundKey]?.takeIf(String::isNotBlank),
                volumeButtons = preferences[volumeKey]
                    ?.let { name -> VolumeButtons.entries.firstOrNull { it.name == name } }
                    ?: VolumeButtons.Volume,
                autoHomeClock = preferences[autoHomeKey] ?: true,
                homeZone = preferences[homeZoneKey]?.takeIf(String::isNotBlank),
            )
        }
        .flowOn(Dispatchers.IO)

    suspend fun setSnoozeMinutes(minutes: Int) {
        context.clockData.edit { it[snoozeKey] = minutes }
    }

    suspend fun setSilenceAfterMinutes(minutes: Int) {
        context.clockData.edit { it[silenceKey] = minutes }
    }

    suspend fun setTimeFormat(format: TimeFormat) {
        context.clockData.edit { it[formatKey] = format.name }
        // The widgets write times in this format too.
        ClockWidgets.refreshSoon(context)
    }

    suspend fun setCrescendo(on: Boolean) {
        context.clockData.edit { it[crescendoKey] = on }
    }

    /** Null goes back to the phone's default alarm sound. */
    suspend fun setTimerSound(sound: String?) {
        context.clockData.edit { if (sound.isNullOrBlank()) it.remove(timerSoundKey) else it[timerSoundKey] = sound }
    }

    suspend fun setVolumeButtons(choice: VolumeButtons) {
        context.clockData.edit { it[volumeKey] = choice.name }
    }

    suspend fun setAutoHomeClock(on: Boolean) {
        context.clockData.edit { it[autoHomeKey] = on }
    }

    suspend fun setHomeZone(zone: String) {
        context.clockData.edit { it[homeZoneKey] = zone }
    }

    /** Saves [zone] as home only when none is saved yet: the first start's own time zone. */
    suspend fun keepFirstHomeZone(zone: String) {
        context.clockData.edit { if (it[homeZoneKey].isNullOrBlank()) it[homeZoneKey] = zone }
    }

    companion object {
        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}
