package app.time.clock.util

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** How times, countdowns and the stopwatch are written. */
class TimeTextTest {

    private lateinit var previous: Locale

    // The text depends on the phone's language, so the tests use one language.
    @Before
    fun useOneLanguage() {
        previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLanguage() {
        Locale.setDefault(previous)
    }

    @Test
    fun a24HourClockAlwaysHasTwoDigits() {
        assertEquals("00:05", TimeText.clock(hour = 0, minute = 5, use24 = true))
        assertEquals("07:30", TimeText.clock(hour = 7, minute = 30, use24 = true))
        assertEquals("23:59", TimeText.clock(hour = 23, minute = 59, use24 = true))
    }

    @Test
    fun a12HourClockUsesAmPmAndShows12AtMidnightAndNoon() {
        assertEquals("12:00 AM", TimeText.clock(hour = 0, minute = 0, use24 = false))
        assertEquals("11:59 AM", TimeText.clock(hour = 11, minute = 59, use24 = false))
        assertEquals("12:00 PM", TimeText.clock(hour = 12, minute = 0, use24 = false))
        assertEquals("1:05 PM", TimeText.clock(hour = 13, minute = 5, use24 = false))
        assertEquals("11:59 PM", TimeText.clock(hour = 23, minute = 59, use24 = false))
    }

    @Test
    fun aCountdownShowsHoursOnlyWhenThereAreSome() {
        assertEquals("07:00", TimeText.duration(7 * 60_000L))
        assertEquals("01:00", TimeText.duration(60_000L))
        assertEquals("01:01", TimeText.duration(61_000L))
        assertEquals("1:00:00", TimeText.duration(3_600_000L))
        assertEquals("1:01:01", TimeText.duration(3_661_000L))
    }

    @Test
    fun aCountdownRoundsUpSoZeroMeansDone() {
        assertEquals("00:01", TimeText.duration(1L))
        assertEquals("00:01", TimeText.duration(400L))
        assertEquals("00:01", TimeText.duration(999L))
        assertEquals("00:01", TimeText.duration(1_000L))
        assertEquals("00:00", TimeText.duration(0L))
    }

    @Test
    fun theLastSecondOfACountdownStillShowsOneSecond() {
        assertEquals("01:00", TimeText.duration(59_999L))
        assertEquals("00:59", TimeText.duration(59_000L))
    }

    @Test
    fun aCountdownNeverGoesBelowZero() {
        assertEquals("00:00", TimeText.duration(-5_000L))
    }

    @Test
    fun theStopwatchShowsHundredthsUnderAnHour() {
        assertEquals("00:00.00", TimeText.stopwatch(0L))
        assertEquals("00:00.01", TimeText.stopwatch(10L))
        assertEquals("00:01.23", TimeText.stopwatch(1_234L))
        assertEquals("00:59.99", TimeText.stopwatch(59_999L))
        assertEquals("01:00.00", TimeText.stopwatch(60_000L))
        assertEquals("59:59.99", TimeText.stopwatch(3_599_990L))
    }

    @Test
    fun theStopwatchShowsWholeSecondsAfterAnHour() {
        assertEquals("1:00:00", TimeText.stopwatch(3_600_000L))
        assertEquals("1:01:01", TimeText.stopwatch(3_661_234L))
    }

    @Test
    fun theStopwatchNeverGoesBelowZero() {
        assertEquals("00:00.00", TimeText.stopwatch(-1L))
    }

    @Test
    fun aRoughLengthNamesHoursAndMinutes() {
        assertEquals("less than a minute", TimeText.rough(0L))
        assertEquals("1 min", TimeText.rough(30_000L))
        assertEquals("1 min", TimeText.rough(60_000L))
        assertEquals("2 min", TimeText.rough(90_000L))
        assertEquals("1 hr", TimeText.rough(3_600_000L))
        assertEquals("1 hr 1 min", TimeText.rough(3_660_000L))
        assertEquals("2 hr 5 min", TimeText.rough(7_500_000L))
    }

    @Test
    fun aNegativeRoughLengthIsLessThanAMinute() {
        assertEquals("less than a minute", TimeText.rough(-1_000L))
    }
}
