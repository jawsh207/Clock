package app.time.clock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pause, resume, +1 minute and reset: what the Timer tab and the notification's buttons do. */
class TimerChangesTest {

    private val minute = Timer.MINUTE

    /** A 5-minute timer that started at phone time 1 000 and wall time 1 000 000. */
    private fun running() = Timer(id = 1, totalMillis = 5 * minute, endAt = 1_000_000 + 5 * minute, endAtElapsed = 1_000 + 5 * minute)

    @Test
    fun pauseKeepsTheTimeLeft() {
        val paused = running().paused(phone = 1_000 + 2 * minute)!!
        assertFalse(paused.running)
        assertEquals(3 * minute, paused.remainingMillis)
    }

    @Test
    fun aTimerThatHasEndedCannotBePaused() {
        assertNull(running().paused(phone = 1_000 + 6 * minute))
    }

    @Test
    fun resumeCountsTheTimeLeftFromNow() {
        val paused = running().paused(phone = 1_000 + 2 * minute)!!
        val resumed = paused.resumed(wall = 5_000_000, phone = 50_000)!!
        assertTrue(resumed.running)
        assertEquals(50_000 + 3 * minute, resumed.endAtElapsed)
        assertEquals(5_000_000 + 3 * minute, resumed.endAt)
        assertNull(running().resumed(wall = 0, phone = 0))
    }

    @Test
    fun aMinuteMoreOnARunningTimerMovesItsEnd() {
        val longer = running().plusMinute(wall = 0, phone = 1_000 + minute)
        assertEquals(1_000 + 6 * minute, longer.endAtElapsed)
        assertEquals(6 * minute, longer.totalMillis)
    }

    @Test
    fun aMinuteMoreOnAPausedTimerAddsToTheTimeLeft() {
        val paused = running().paused(phone = 1_000 + 2 * minute)!!
        val longer = paused.plusMinute(wall = 0, phone = 0)
        assertFalse(longer.running)
        assertEquals(4 * minute, longer.remainingMillis)
    }

    @Test
    fun aMinuteMoreOnADoneTimerStartsAMinute() {
        val done = running().copy(endAt = null, endAtElapsed = null, remainingMillis = 0)
        val again = done.plusMinute(wall = 9_000_000, phone = 90_000)
        assertTrue(again.running)
        assertEquals(90_000 + minute, again.endAtElapsed)
        assertEquals(minute, again.remaining(90_000))
    }

    @Test
    fun aMinuteMoreOnATimerWhoseEndJustPassedStartsAMinute() {
        // It is ringing: its end passed, but it is not yet written down as done.
        val again = running().plusMinute(wall = 0, phone = 1_000 + 6 * minute)
        assertEquals(minute, again.remaining(1_000 + 6 * minute))
    }

    @Test
    fun afterARebootTheTimeLeftComesFromTheWallClock() {
        // The phone had been on for days, and its own clock has just started again.
        val before = Timer(id = 1, totalMillis = 5 * minute, endAt = 1_000_000 + 5 * minute, endAtElapsed = 400_000_000)
        val after = before.restored(wall = 1_000_000 + 2 * minute, phone = 9_000, rebooted = true)
        assertEquals(3 * minute, after.remaining(9_000))
        assertEquals(before.endAt, after.endAt)
        // A second pass in the same start changes nothing.
        assertEquals(after, after.restored(wall = 1_000_000 + 2 * minute, phone = 9_000, rebooted = false))
        assertTrue(before.restored(wall = 1_000_000 + 6 * minute, phone = 9_000, rebooted = true).done(9_000))
    }

    @Test
    fun aClockChangeKeepsTheTimeLeftAndAPausedTimerIsLeftAlone() {
        val after = running().restored(wall = 77_000_000, phone = 1_000 + 2 * minute, rebooted = false)
        assertEquals(3 * minute, after.remaining(1_000 + 2 * minute))
        assertEquals(77_000_000 + 3 * minute, after.endAt)
        val paused = running().paused(phone = 1_000 + 2 * minute)!!
        assertEquals(paused, paused.restored(wall = 0, phone = 0, rebooted = true))
    }

    @Test
    fun onlyATimerPausedPartWayCanBeSwipedAway() {
        val paused = running().paused(phone = 1_000 + 2 * minute)!!
        assertTrue(paused.pausedPartWay)
        assertFalse(running().pausedPartWay)
        assertFalse(paused.resumed(wall = 0, phone = 0)!!.pausedPartWay)
        assertFalse(paused.reset().pausedPartWay)
        assertFalse(paused.copy(remainingMillis = 0).pausedPartWay)
    }

    @Test
    fun resetGoesBackToTheFullLengthPaused() {
        val reset = running().reset()
        assertFalse(reset.running)
        assertEquals(5 * minute, reset.remainingMillis)
    }
}
