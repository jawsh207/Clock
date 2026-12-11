package app.time.clock.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One countdown. While it runs, [endAtElapsed] is the moment it finishes on the phone's own clock,
 * so a change to the wall clock does not move it. [endAt] is that same moment in wall-clock time,
 * which puts the timer back after a reboot, when the phone's own clock starts again at 0.
 * While it is paused, both are null and [remainingMillis] holds the time left.
 */
data class Timer(
    val id: Long,
    val label: String = "",
    val totalMillis: Long,
    val endAt: Long? = null,
    val endAtElapsed: Long? = null,
    val remainingMillis: Long = 0L,
) {
    val running: Boolean get() = endAtElapsed != null

    /** Milliseconds left at [now], on the phone's own clock. A passed end shows 0. */
    fun remaining(now: Long): Long = endAtElapsed?.let { (it - now).coerceAtLeast(0L) } ?: remainingMillis

    /** True when the countdown has reached 0 and is still in the list. */
    fun done(now: Long): Boolean = remaining(now) == 0L
}

fun Timer.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("label", label)
    put("total", totalMillis)
    endAt?.let { put("endAt", it) }
    endAtElapsed?.let { put("endAtElapsed", it) }
    put("remaining", remainingMillis)
}

fun timerFromJson(json: JSONObject): Timer = Timer(
    id = json.optLong("id"),
    label = json.optString("label"),
    totalMillis = json.optLong("total"),
    endAt = if (json.has("endAt")) json.optLong("endAt") else null,
    endAtElapsed = if (json.has("endAtElapsed")) json.optLong("endAtElapsed") else null,
    remainingMillis = json.optLong("remaining"),
)

/**
 * A saved timer that can be started again, such as an "Egg" timer of 7 minutes.
 * The name and the length are what identify it, so saving the same pair twice does not duplicate it.
 */
data class TimerPreset(
    val label: String,
    val totalMillis: Long,
)

fun TimerPreset.toJson(): JSONObject = JSONObject().apply {
    put("label", label)
    put("total", totalMillis)
}

fun presetFromJson(json: JSONObject): TimerPreset = TimerPreset(
    label = json.optString("label"),
    totalMillis = json.optLong("total"),
)

fun encodePresets(presets: List<TimerPreset>): String {
    val array = JSONArray()
    presets.forEach { array.put(it.toJson()) }
    return array.toString()
}

fun decodePresets(text: String?): List<TimerPreset> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::presetFromJson)
        }
    }.getOrDefault(emptyList())
}

fun encodeTimers(timers: List<Timer>): String {
    val array = JSONArray()
    timers.forEach { array.put(it.toJson()) }
    return array.toString()
}

fun decodeTimers(text: String?): List<Timer> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::timerFromJson)
        }
    }.getOrDefault(emptyList())
}
