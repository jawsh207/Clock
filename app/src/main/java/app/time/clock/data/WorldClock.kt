package app.time.clock.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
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

/** Old country-wide ids such as "US/Central": not a place, so the picker leaves them out. */
private val LEGACY_COUNTRY_IDS = setOf(
    "US", "Canada", "Mexico", "Brazil", "Chile", "Cuba", "Egypt", "Eire", "GB", "GB-Eire",
    "Hongkong", "Iceland", "Iran", "Israel", "Jamaica", "Japan", "Kwajalein", "Libya", "Navajo",
    "NZ", "NZ-CHAT", "Poland", "Portugal", "PRC", "ROC", "ROK", "Singapore", "Turkey", "W-SU",
)

/**
 * Every place this phone offers, without the technical ids and without two ids for one city
 * ("America/Buenos_Aires" and "America/Argentina/Buenos_Aires" both mean Buenos Aires).
 */
fun zoneIds(): List<String> = ZoneId.getAvailableZoneIds()
    .filter { id ->
        id.contains('/') &&
            !id.startsWith("Etc/") &&
            !id.startsWith("SystemV/") &&
            id.substringBefore('/') !in LEGACY_COUNTRY_IDS
    }
    .sortedWith(compareBy({ zoneCityName(it) }, { it.length }, { it }))
    .distinctBy { zoneCityName(it) }
    .sortedBy { zoneCityName(it) }

/** Drops ids this phone no longer knows, so a time zone update cannot leave a dead place behind. */
fun knownZones(zones: List<String>): List<String> =
    zones.filter { id -> runCatching { ZoneId.of(id) }.isSuccess }

/** "14:05" or "2:05 PM": the time in [zone] at [now]. */
fun timeText(now: Long, zone: ZoneId, use24: Boolean): String {
    val pattern = if (use24) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
        .format(Instant.ofEpochMilli(now).atZone(zone))
}

/** "Thursday 10 December": the date in [zone] at [now]. */
fun dateText(now: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())
        .format(Instant.ofEpochMilli(now).atZone(zone))

/** "GMT", "GMT+05:30" or "GMT-08:00" for [zone] at [now], daylight saving included. */
fun offsetLabel(zone: ZoneId, now: Long): String {
    val offset: ZoneOffset = zone.rules.getOffset(Instant.ofEpochMilli(now))
    return if (offset.totalSeconds == 0) "GMT" else "GMT" + offset.id
}

/** 1 when [zone] is a day ahead of [home] at [now], -1 when a day behind, 0 on the same day. */
fun dayDifference(now: Long, zone: ZoneId, home: ZoneId): Int {
    val there = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val here = Instant.ofEpochMilli(now).atZone(home).toLocalDate()
    return there.compareTo(here).coerceIn(-1, 1)
}

/**
 * The home time zone the Clock tab adds, or null when it adds none: the setting is off, there is
 * no home yet, or the phone's zone keeps home's time at [now]. Zones are compared by their offset
 * now, as on the system's clock app, so a neighbouring zone with the same time adds nothing.
 */
fun awayHomeZone(auto: Boolean, homeId: String?, phone: ZoneId, now: Long): ZoneId? {
    if (!auto || homeId.isNullOrBlank()) return null
    val home = runCatching { ZoneId.of(homeId) }.getOrNull() ?: return null
    val instant = java.time.Instant.ofEpochMilli(now)
    return home.takeIf { it.rules.getOffset(instant) != phone.rules.getOffset(instant) }
}
