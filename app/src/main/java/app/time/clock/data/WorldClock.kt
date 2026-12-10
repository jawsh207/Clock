package app.time.clock.data

import java.time.ZoneId
import org.json.JSONArray

/**
 * The places on the world clock, as a JSON list of zone ids such as "Europe/Paris".
 * The ids come from the phone's own time zone database.
 */
fun encodeZones(zones: List<String>): String = JSONArray(zones).toString()

fun decodeZones(text: String?): List<String>? {
    if (text == null) return null
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index -> array.optString(index).takeIf { it.isNotBlank() } }
    }.getOrDefault(emptyList())
}

/** The major places the clock shows until the user changes the list. */
private val DEFAULT_ZONE_IDS = listOf(
    "Europe/London",
    "Europe/Paris",
    "Africa/Johannesburg",
    "Asia/Dubai",
    "Asia/Kolkata",
    "Asia/Singapore",
    "Asia/Shanghai",
    "Asia/Tokyo",
    "Australia/Sydney",
    "America/Sao_Paulo",
    "America/New_York",
    "America/Los_Angeles",
)

/** The default places, keeping only the ones this phone knows. */
fun defaultZones(): List<String> {
    val known = ZoneId.getAvailableZoneIds()
    return DEFAULT_ZONE_IDS.filter { it in known }
}

/** The city for a zone id: "America/New_York" is "New York". */
fun zoneCityName(id: String): String =
    id.substringAfterLast('/').replace('_', ' ').ifBlank { id }

/** Every zone id this phone offers, without the technical ones. */
fun zoneIds(): List<String> = ZoneId.getAvailableZoneIds()
    .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }
    .sortedBy { zoneCityName(it) }
