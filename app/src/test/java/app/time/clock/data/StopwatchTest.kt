package app.time.clock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The saved stopwatch: running, paused, laps, a reboot, and a save and load. */
class StopwatchTest {

    @Test
    fun aClearedStopwatchShowsNothing() {
        assertTrue(Stopwatch().cleared)
        assertEquals(0L, Stopwatch().elapsed(5_000))
    }

    @Test
    fun itCountsWhileRunningAndHoldsWhenPaused() {
        val running = Stopwatch().started(wall = 100_000, phone = 1_000)
        assertEquals(4_000L, running.elapsed(5_000))
        val paused = running.paused(phone = 5_000)
        assertFalse(paused.running)
        assertEquals(4_000L, paused.elapsed(60_000))
        // Started again, it goes on from where it stopped.
        assertEquals(6_000L, paused.started(wall = 0, phone = 70_000).elapsed(72_000))
    }

    @Test
    fun lapsKeepTheTimeAtEachLap() {
        val running = Stopwatch().started(wall = 0, phone = 0)
        val laps = running.lapped(phone = 1_000).lapped(phone = 3_500)
        assertEquals(listOf(1_000L, 3_500L), laps.laps)
        // A paused stopwatch takes no laps.
        val paused = laps.paused(phone = 4_000)
        assertEquals(paused, paused.lapped(phone = 5_000))
    }

    @Test
    fun aRebootCarriesARunningStopwatchOnTheWallClock() {
        // Started at wall 1 000 000 with 2 s on it; the phone restarted and its clock is at 500.
        val before = Stopwatch(baseMillis = 2_000, startedAtElapsed = 900_000, startedAtWall = 1_000_000)
        val after = before.afterReboot(wall = 1_010_000, phone = 500)
        assertEquals(12_000L, after.elapsed(500))
        assertEquals(13_000L, after.elapsed(1_500))
    }

    @Test
    fun aRebootLeavesAPausedStopwatchPaused() {
        val paused = Stopwatch(baseMillis = 2_000, laps = listOf(1_000))
        val after = paused.afterReboot(wall = 1_010_000, phone = 500)
        assertEquals(paused, after)
        assertFalse(after.running)
        assertEquals(2_000L, after.elapsed(90_000))
    }

    @Test
    fun itSurvivesASaveAndLoad() {
        val saved = Stopwatch(baseMillis = 1_234, startedAtElapsed = 55, startedAtWall = 99, laps = listOf(10, 20))
        assertEquals(saved, decodeStopwatch(saved.toJson()))
        assertEquals(Stopwatch(), decodeStopwatch("not json"))
    }
}
