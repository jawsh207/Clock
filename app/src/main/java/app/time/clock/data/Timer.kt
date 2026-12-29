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

    /** True when the timer is paused with some, but not all, of its time left. */
    val pausedPartWay: Boolean get() = !running && remainingMillis in 1 until totalMillis

    /** Milliseconds left at [now], on the phone's own clock. A passed end shows 0. */
    fun remaining(now: Long): Long = endAtElapsed?.let { (it - now).coerceAtLeast(0L) } ?: remainingMillis

    /** True when the countdown has reached 0 and is still in the list. */
    fun done(now: Long): Boolean = remaining(now) == 0L

    /** The timer stopped with the time it has left at [phone], or null when it has none to keep. */
    fun paused(phone: Long): Timer? {
        if (!running) return null
        val left = remaining(phone)
        if (left <= 0L) return null
        return copy(endAt = null, endAtElapsed = null, remainingMillis = left)
    }

    /** The paused timer counting again from [wall] and [phone], or null when it is not paused. */
    fun resumed(wall: Long, phone: Long): Timer? {
        if (running || remainingMillis <= 0L) return null
        return copy(endAt = wall + remainingMillis, endAtElapsed = phone + remainingMillis, remainingMillis = 0L)
    }

    /**
     * The timer with one more minute, as on the system's clock app. A running or paused timer
     * gets it on top of its time left; a done timer starts again with one minute. Its length
     * grows by the same minute, so the progress ring stays true.
     */
    fun plusMinute(wall: Long, phone: Long): Timer = when {
        running && !done(phone) -> copy(
            totalMillis = totalMillis + MINUTE,
            endAt = endAt?.plus(MINUTE),
            endAtElapsed = endAtElapsed?.plus(MINUTE),
        )

        !running && remainingMillis > 0L -> copy(
            totalMillis = totalMillis + MINUTE,
            remainingMillis = remainingMillis + MINUTE,
        )

        else -> copy(
            totalMillis = totalMillis.coerceAtLeast(MINUTE),
            endAt = wall + MINUTE,
            endAtElapsed = phone + MINUTE,
            remainingMillis = 0L,
        )
    }

    /** The timer back at its full length, paused, ready to start again. */
    fun reset(): Timer = copy(endAt = null, endAtElapsed = null, remainingMillis = totalMillis)

    /**
     * The timer as it should be after the app starts or the phone restarts. A paused one stays as
     * it is. After a reboot the phone's own clock started again, so the time left comes from the
     * wall clock. A timer whose end has passed is done.
     */
    fun restored(wall: Long, phone: Long, rebooted: Boolean): Timer {
        if (endAt == null && endAtElapsed == null) return this
        val left = if (endAtElapsed == null || (rebooted && endAt != null)) (endAt ?: 0L) - wall else endAtElapsed - phone
        return if (left > 0L) {
            copy(endAt = wall + left, endAtElapsed = phone + left)
        } else {
            copy(endAt = null, endAtElapsed = null, remainingMillis = 0L)
        }
    }

    companion object {
        const val MINUTE = 60_000L
    }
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
