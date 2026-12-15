package app.time.clock.data

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the Clock tab adds the home time: only away from home, and only when it is on. */
class HomeClockTest {

    private val now = 1_780_000_000_000L // June 2026
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun awayFromHomeTheHomeZoneShows() {
        assertEquals(newYork, awayHomeZone(true, "America/New_York", ZoneId.of("Europe/Paris"), now))
    }

    @Test
    fun atHomeNothingShows() {
        assertNull(awayHomeZone(true, "America/New_York", newYork, now))
    }

    @Test
    fun aZoneWithTheSameTimeCountsAsHome() {
        // Toronto keeps New York's time, so no second clock.
        assertNull(awayHomeZone(true, "America/New_York", ZoneId.of("America/Toronto"), now))
    }

    @Test
    fun theSettingOffOrNoHomeShowsNothing() {
        assertNull(awayHomeZone(false, "America/New_York", ZoneId.of("Europe/Paris"), now))
        assertNull(awayHomeZone(true, null, ZoneId.of("Europe/Paris"), now))
        assertNull(awayHomeZone(true, "Not/AZone", ZoneId.of("Europe/Paris"), now))
    }
}
