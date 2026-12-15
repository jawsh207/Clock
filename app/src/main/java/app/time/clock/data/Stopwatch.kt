package app.time.clock.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The stopwatch, saved so its notification's buttons work with the app closed. While it runs,
 * [startedAtElapsed] is when this stretch began on the phone's own clock, which a change to the
 * wall clock does not move, and [startedAtWall] is the same moment in wall-clock time, which
 * carries it over a reboot. [baseMillis] is the time from the stretches before. [laps] holds the
 * elapsed time at each lap, oldest first.
 */
data class Stopwatch(
    val baseMillis: Long = 0L,
    val startedAtElapsed: Long? = null,
    val startedAtWall: Long? = null,
    val laps: List<Long> = emptyList(),
) {
    val running: Boolean get() = startedAtElapsed != null

    /** True when there is nothing to show: not running, at 0, no laps. */
    val cleared: Boolean get() = !running && baseMillis == 0L && laps.isEmpty()

    /** The time on the stopwatch at [phone], on the phone's own clock. */
    fun elapsed(phone: Long): Long =
        baseMillis + (startedAtElapsed?.let { (phone - it).coerceAtLeast(0L) } ?: 0L)

    fun started(wall: Long, phone: Long): Stopwatch =
        if (running) this else copy(startedAtElapsed = phone, startedAtWall = wall)

    fun paused(phone: Long): Stopwatch =
        if (!running) this else copy(baseMillis = elapsed(phone), startedAtElapsed = null, startedAtWall = null)

    fun lapped(phone: Long): Stopwatch = if (!running) this else copy(laps = laps + elapsed(phone))

    /**
     * The phone's own clock starts again at 0 after a reboot, so a running stopwatch is carried
     * over on the wall clock: the time since it started is added to [baseMillis].
     */
    fun afterReboot(wall: Long, phone: Long): Stopwatch {
        val since = startedAtWall ?: return copy(startedAtElapsed = null)
        if (!running) return this
        return copy(
            baseMillis = baseMillis + (wall - since).coerceAtLeast(0L),
            startedAtElapsed = phone,
            startedAtWall = wall,
        )
    }
}

fun Stopwatch.toJson(): String = JSONObject().apply {
    put("base", baseMillis)
    startedAtElapsed?.let { put("startedAtElapsed", it) }
    startedAtWall?.let { put("startedAtWall", it) }
    put("laps", JSONArray().also { array -> laps.forEach { array.put(it) } })
}.toString()

fun decodeStopwatch(text: String?): Stopwatch {
    if (text.isNullOrBlank()) return Stopwatch()
    return runCatching {
        val json = JSONObject(text)
        val laps = json.optJSONArray("laps")
        Stopwatch(
            baseMillis = json.optLong("base"),
            startedAtElapsed = if (json.has("startedAtElapsed")) json.optLong("startedAtElapsed") else null,
            startedAtWall = if (json.has("startedAtWall")) json.optLong("startedAtWall") else null,
            laps = if (laps == null) emptyList() else (0 until laps.length()).map { laps.optLong(it) },
        )
    }.getOrDefault(Stopwatch())
}
