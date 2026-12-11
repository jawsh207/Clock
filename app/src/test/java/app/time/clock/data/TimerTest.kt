package app.time.clock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timer maths: how much time is left, and when it has reached 0. */
class TimerTest {

    @Test
    fun runningTimerCountsDownToItsEnd() {
        val timer = Timer(id = 1, totalMillis = 60_000, endAtElapsed = 60_000)
        assertTrue(timer.running)
        assertEquals(60_000L, timer.remaining(0))
        assertEquals(1L, timer.remaining(59_999))
        assertEquals(0L, timer.remaining(60_000))
    }

    @Test
    fun aChangedWallClockDoesNotMoveARunningTimer() {
        // The wall clock says the end has passed, but the phone's own clock is the one that counts.
        val timer = Timer(id = 1, totalMillis = 60_000, endAt = 5_000, endAtElapsed = 60_000)
        assertEquals(30_000L, timer.remaining(30_000))
        assertFalse(timer.done(30_000))
    }

    @Test
    fun passedEndNeverGivesLessThanZero() {
        val timer = Timer(id = 1, totalMillis = 60_000, endAtElapsed = 60_000)
        assertEquals(0L, timer.remaining(70_000))
        assertTrue(timer.done(70_000))
        assertFalse(timer.done(50_000))
    }

    @Test
    fun pausedTimerKeepsTheTimeLeft() {
        val timer = Timer(id = 1, totalMillis = 60_000, remainingMillis = 4_321)
        assertFalse(timer.running)
        assertEquals(4_321L, timer.remaining(999_999))
        assertFalse(timer.done(999_999))
    }

    @Test
    fun aTimerWithNoTimeLeftIsDone() {
        assertTrue(Timer(id = 1, totalMillis = 60_000, remainingMillis = 0).done(0))
        assertTrue(Timer(id = 1, totalMillis = 60_000, endAtElapsed = 5_000).done(5_000))
    }
}

/** The stored timers: writing them down and reading them back. */
class TimerStoreJsonTest {

    @Test
    fun runningAndPausedTimersSurviveARoundTrip() {
        val timers = listOf(
            Timer(
                id = 7,
                label = "Egg",
                totalMillis = 420_000,
                endAt = 1_700_000_000_000,
                endAtElapsed = 1_200_000,
            ),
            Timer(id = 8, label = "Hair dye", totalMillis = 2_400_000, remainingMillis = 1_200_000),
            Timer(id = 9, totalMillis = 3_600_000, endAt = 1_700_000_000_000, remainingMillis = 0),
        )
        assertEquals(timers, decodeTimers(encodeTimers(timers)))
    }

    @Test
    fun aRunningTimerComesBackRunning() {
        val timer = Timer(
            id = 7,
            label = "Egg",
            totalMillis = 420_000,
            endAt = 1_700_000_000_000,
            endAtElapsed = 1_200_000,
        )
        val back = decodeTimers(encodeTimers(listOf(timer))).single()
        assertTrue(back.running)
        assertEquals(1_700_000_000_000L, back.endAt)
        assertEquals(1_200_000L, back.endAtElapsed)
        assertEquals("Egg", back.label)
    }

    @Test
    fun aPausedTimerComesBackPaused() {
        val timer = Timer(id = 8, totalMillis = 2_400_000, remainingMillis = 900_000)
        val back = decodeTimers(encodeTimers(listOf(timer))).single()
        assertFalse(back.running)
        assertNull(back.endAt)
        assertEquals(900_000L, back.remainingMillis)
    }

    @Test
    fun anEmptyOrBrokenListGivesNoTimers() {
        assertTrue(decodeTimers(null).isEmpty())
        assertTrue(decodeTimers("").isEmpty())
        assertTrue(decodeTimers("not json").isEmpty())
        assertTrue(decodeTimers("[]").isEmpty())
    }

    @Test
    fun aBrokenEntryIsSkippedAndTheRestAreKept() {
        val text = "[{\"id\":7,\"label\":\"Egg\",\"total\":420000,\"endAt\":1700000000000}, 5]"
        val timers = decodeTimers(text)
        assertEquals(1, timers.size)
        assertEquals("Egg", timers.single().label)
    }

    @Test
    fun savedTimersSurviveARoundTrip() {
        val presets = listOf(
            TimerPreset(label = "Egg", totalMillis = 420_000),
            TimerPreset(label = "Hair dye", totalMillis = 2_400_000),
        )
        assertEquals(presets, decodePresets(encodePresets(presets)))
    }

    @Test
    fun savedTimersWithNoNameStillKeepTheirLength() {
        val back = decodePresets(encodePresets(listOf(TimerPreset(label = "", totalMillis = 300_000))))
        assertEquals(listOf(TimerPreset("", 300_000)), back)
    }

    @Test
    fun anEmptyOrBrokenSavedListGivesNothing() {
        assertTrue(decodePresets(null).isEmpty())
        assertTrue(decodePresets("junk").isEmpty())
    }
}
