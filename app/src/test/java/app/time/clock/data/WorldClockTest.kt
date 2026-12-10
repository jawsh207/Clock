package app.time.clock.data

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The zone helpers behind the world clock: the names, the saved list and the offered ids. */
class WorldClockTest {

    @Test
    fun cityNameIsTheLastPartOfTheId() {
        assertEquals("New York", zoneCityName("America/New_York"))
        assertEquals("Paris", zoneCityName("Europe/Paris"))
        assertEquals("Indianapolis", zoneCityName("America/Indiana/Indianapolis"))
    }

    @Test
    fun cityNameOfAnIdWithoutASlashIsTheId() {
        assertEquals("UTC", zoneCityName("UTC"))
        // No city part: showing the whole id is better than showing nothing.
        assertEquals("/", zoneCityName("/"))
    }

    @Test
    fun missingTextIsNotAnEmptyList() {
        // Null means "the user never changed the list", so the default places still show.
        assertNull(decodeZones(null))
    }

    @Test
    fun emptyTextIsAnEmptyList() {
        // An empty list means the user removed every place, so no default places come back.
        assertEquals(emptyList<String>(), decodeZones("[]"))
    }

    @Test
    fun encodedZonesComeBackInOrder() {
        val zones = listOf("Europe/London", "Asia/Tokyo", "America/New_York")
        assertEquals(zones, decodeZones(encodeZones(zones)))
    }

    @Test
    fun blankEntriesAreDropped() {
        assertEquals(listOf("Europe/Paris"), decodeZones("""["Europe/Paris",""," "]"""))
    }

    @Test
    fun brokenTextIsAnEmptyList() {
        assertEquals(emptyList<String>(), decodeZones("not json"))
        assertEquals(emptyList<String>(), decodeZones("""{"a":1}"""))
    }

    @Test
    fun defaultPlacesAreKnownToJavaTime() {
        val zones = defaultZones()
        assertTrue(zones.isNotEmpty())
        zones.forEach { id -> ZoneId.of(id) }
        assertEquals(zones.size, zones.distinct().size)
    }

    @Test
    fun offeredZonesLeaveOutTheTechnicalIds() {
        val zones = zoneIds()
        assertTrue(zones.isNotEmpty())
        assertTrue(zones.contains("Europe/Paris"))
        zones.forEach { id ->
            assertTrue("no slash: $id", id.contains('/'))
            assertFalse("technical id: $id", id.startsWith("Etc/"))
            assertFalse("technical id: $id", id.startsWith("SystemV/"))
        }
    }

    @Test
    fun offeredZonesHaveOneIdPerCity() {
        val names = zoneIds().map { zoneCityName(it) }
        assertEquals(names.size, names.distinct().size)
        // "America/Buenos_Aires" and "America/Argentina/Buenos_Aires" both mean one city.
        assertEquals(1, names.count { it == "Buenos Aires" })
    }

    @Test
    fun offeredZonesLeaveOutOldCountryIds() {
        val zones = zoneIds()
        assertFalse(zones.contains("US/Central"))
        assertFalse(zones.contains("Canada/Eastern"))
    }

    @Test
    fun unknownZoneIdsAreDropped() {
        assertEquals(
            listOf("Europe/Paris", "Asia/Tokyo"),
            knownZones(listOf("Europe/Paris", "Mars/Olympus_Mons", "Asia/Tokyo")),
        )
    }

    @Test
    fun timeIsWrittenInBothForms() {
        val utc = ZoneId.of("UTC")
        val now = java.time.Instant.parse("2026-12-10T14:05:00Z").toEpochMilli()
        assertEquals("14:05", timeText(now, utc, use24 = true))

        val locale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.US)
            assertEquals("2:05 PM", timeText(now, utc, use24 = false))
        } finally {
            java.util.Locale.setDefault(locale)
        }
    }

    @Test
    fun dateIsWrittenInWords() {
        val now = java.time.Instant.parse("2026-12-10T14:05:00Z").toEpochMilli()
        val locale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.US)
            assertEquals("Thursday 10 December", dateText(now, ZoneId.of("UTC")))
            // 14:05 in UTC is already the next day in Auckland.
            assertEquals("Friday 11 December", dateText(now, ZoneId.of("Pacific/Auckland")))
        } finally {
            java.util.Locale.setDefault(locale)
        }
    }

    @Test
    fun offsetIsWrittenFromGmt() {
        val now = java.time.Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        assertEquals("GMT", offsetLabel(ZoneId.of("UTC"), now))
        assertEquals("GMT+05:30", offsetLabel(ZoneId.of("Asia/Kolkata"), now))
        assertEquals("GMT+14:00", offsetLabel(ZoneId.of("Pacific/Kiritimati"), now))
        assertEquals("GMT-08:00", offsetLabel(ZoneId.of("America/Los_Angeles"), now))
    }

    @Test
    fun offsetFollowsDaylightSaving() {
        // The United States turns its clocks forward at 02:00 on 8 March 2026.
        val before = java.time.Instant.parse("2026-03-08T06:59:00Z").toEpochMilli()
        val after = java.time.Instant.parse("2026-03-08T07:01:00Z").toEpochMilli()
        val newYork = ZoneId.of("America/New_York")
        assertEquals("GMT-05:00", offsetLabel(newYork, before))
        assertEquals("GMT-04:00", offsetLabel(newYork, after))
    }

    @Test
    fun dayDifferenceAcrossTheDateLine() {
        val home = ZoneId.of("UTC")
        val lateNight = java.time.Instant.parse("2026-12-10T23:30:00Z").toEpochMilli()
        assertEquals(1, dayDifference(lateNight, ZoneId.of("Pacific/Auckland"), home))
        assertEquals(0, dayDifference(lateNight, ZoneId.of("America/New_York"), home))

        val earlyMorning = java.time.Instant.parse("2026-12-10T02:00:00Z").toEpochMilli()
        assertEquals(-1, dayDifference(earlyMorning, ZoneId.of("Pacific/Honolulu"), home))
    }

    @Test
    fun offeredZonesAreSortedByCity() {
        val names = zoneIds().map { zoneCityName(it) }
        assertEquals(names.sorted(), names)
        assertEquals(zoneIds().size, zoneIds().distinct().size)
    }
}
