package app.time.clock.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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
 * so an alarm or a timer still rings after a reboot. What the older version saved is moved here
 * once, so nothing is lost.
 */
private object ClockData {

    @Volatile
    private var store: DataStore<Preferences>? = null

    fun get(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
        store ?: create(context).also { store = it }
    }

    private fun create(context: Context): DataStore<Preferences> {
        val app = context.applicationContext
        val device = app.createDeviceProtectedStorageContext()
        moveToDeviceStorage(app, device)
        return PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { dataFile(device) },
        )
    }

    /** Copies what the older version saved, so no alarm and no timer is lost by the move. */
    private fun moveToDeviceStorage(app: Context, device: Context) {
        val target = dataFile(device)
        val source = dataFile(app)
        if (target.exists() || !source.exists()) return
        runCatching {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = false)
        }
    }

    private fun dataFile(context: Context): File =
        File(File(context.filesDir, "datastore"), "$STORE.preferences_pb")
}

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
    }

    suspend fun delete(id: Long) {
        context.clockData.edit { preferences ->
            preferences[key] = encodeAlarms(decodeAlarms(preferences[key]).filterNot { it.id == id })
        }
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
    }

    suspend fun remove(zone: String) {
        context.clockData.edit { preferences ->
            val list = knownZones(decodeZones(preferences[key]) ?: defaultZones())
            preferences[key] = encodeZones(list - zone)
        }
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
    /** True when a ring may take over the whole screen, over other apps and the lock screen. */
    val fullScreenAlerts: Boolean = true,
    /** True when a ring starts quiet and grows to full volume over half a minute. */
    val crescendo: Boolean = true,
)

enum class TimeFormat { System, H12, H24 }

class SettingsStore private constructor(private val context: Context) {

    private val snoozeKey = intPreferencesKey("snooze_minutes")
    private val silenceKey = intPreferencesKey("silence_after_minutes")
    private val formatKey = stringPreferencesKey("time_format")
    private val fullScreenKey = booleanPreferencesKey("full_screen_alerts")
    private val crescendoKey = booleanPreferencesKey("crescendo")

    val settings: Flow<Settings> = context.clockData.data
        .map { preferences ->
            Settings(
                snoozeMinutes = preferences[snoozeKey] ?: 10,
                silenceAfterMinutes = preferences[silenceKey] ?: 5,
                timeFormat = preferences[formatKey]?.let { name -> TimeFormat.entries.firstOrNull { it.name == name } }
                    ?: TimeFormat.System,
                fullScreenAlerts = preferences[fullScreenKey] ?: true,
                crescendo = preferences[crescendoKey] ?: true,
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
    }

    suspend fun setFullScreenAlerts(on: Boolean) {
        context.clockData.edit { it[fullScreenKey] = on }
    }

    suspend fun setCrescendo(on: Boolean) {
        context.clockData.edit { it[crescendoKey] = on }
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
