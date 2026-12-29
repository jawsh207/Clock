package app.time.clock.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One alarm. [days] holds [java.util.Calendar] days of the week (SUNDAY = 1 … SATURDAY = 7);
 * empty means it rings once, at the next [hour]:[minute].
 */
data class Alarm(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val days: Set<Int> = emptySet(),
    val enabled: Boolean = true,
    val label: String = "",
    val vibrate: Boolean = true,
    val snooze: Boolean = true,
    /** The alarm sound, as a content address. Null uses the phone's default alarm sound. */
    val sound: String? = null,
    /** True when the alarm rang and was not dismissed: the list says it was missed. */
    val missed: Boolean = false,
    /**
     * A ring of a repeating alarm that the user skipped, as its time in milliseconds since 1970:
     * "Dismiss now" on the upcoming-alarm note, or "Skip next" in the list. Rings after it go on.
     */
    val skipAt: Long? = null,
    /**
     * When a snoozed alarm rings again, in milliseconds since 1970. The system forgets a snooze at
     * a reboot or a force stop, so it is kept here to set it again. A time that has passed is over.
     */
    val snoozedUntil: Long? = null,
    /** The ring whose upcoming-alarm note the user swiped away, so that note stays away. */
    val noteSwipedFor: Long? = null,
    /**
     * When the alarm was last set or switched on, in milliseconds since 1970. It tells which day
     * an alarm that rings once was meant for. Null for one saved by an older version.
     */
    val setAt: Long? = null,
) {
    /** True when the alarm rings on set days of the week. */
    val repeats: Boolean get() = days.isNotEmpty()
}

fun Alarm.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("hour", hour)
    put("minute", minute)
    put("days", JSONArray(days.sorted()))
    put("enabled", enabled)
    put("label", label)
    put("vibrate", vibrate)
    put("snooze", snooze)
    sound?.let { put("sound", it) }
    put("missed", missed)
    skipAt?.let { put("skipAt", it) }
    snoozedUntil?.let { put("snoozedUntil", it) }
    noteSwipedFor?.let { put("noteSwipedFor", it) }
    setAt?.let { put("setAt", it) }
}

fun alarmFromJson(json: JSONObject): Alarm = Alarm(
    id = json.optLong("id"),
    hour = json.optInt("hour"),
    minute = json.optInt("minute"),
    days = json.optJSONArray("days")?.let { array ->
        (0 until array.length()).mapNotNull { array.optInt(it).takeIf { day -> day in 1..7 } }.toSet()
    }.orEmpty(),
    enabled = json.optBoolean("enabled", true),
    label = json.optString("label"),
    vibrate = json.optBoolean("vibrate", true),
    snooze = json.optBoolean("snooze", true),
    sound = json.optString("sound").takeIf { it.isNotBlank() },
    missed = json.optBoolean("missed", false),
    skipAt = if (json.has("skipAt")) json.optLong("skipAt") else null,
    snoozedUntil = if (json.has("snoozedUntil")) json.optLong("snoozedUntil") else null,
    noteSwipedFor = if (json.has("noteSwipedFor")) json.optLong("noteSwipedFor") else null,
    setAt = if (json.has("setAt")) json.optLong("setAt") else null,
)

fun encodeAlarms(alarms: List<Alarm>): String {
    val array = JSONArray()
    alarms.forEach { array.put(it.toJson()) }
    return array.toString()
}

fun decodeAlarms(text: String?): List<Alarm> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::alarmFromJson)
        }
    }.getOrDefault(emptyList())
}
