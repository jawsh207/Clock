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
    fun offeredZonesAreSortedByCity() {
        val names = zoneIds().map { zoneCityName(it) }
        assertEquals(names.sorted(), names)
        assertEquals(zoneIds().size, zoneIds().distinct().size)
    }
}
