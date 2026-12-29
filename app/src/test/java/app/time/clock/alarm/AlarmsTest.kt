package app.time.clock.alarm

import app.time.clock.data.Alarm
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The alarm timing maths: when an alarm next rings. */
class AlarmsTest {

    /**
     * A time on [dayOfWeek] of this week, so the tests do not depend on today's date.
     * [daysAhead] moves it on by whole days.
     */
    private fun at(dayOfWeek: Int, hour: Int, minute: Int, daysAhead: Int = 0): Long =
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, dayOfWeek)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, daysAhead)
        }.timeInMillis

    private fun alarm(
        hour: Int,
        minute: Int,
        days: Set<Int> = emptySet(),
        enabled: Boolean = true,
    ) = Alarm(id = 1, hour = hour, minute = minute, days = days, enabled = enabled)

    @Test
    fun oneTimeAlarmLaterTodayRingsToday() {
        val now = at(Calendar.MONDAY, 8, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0), now)
        assertEquals(at(Calendar.MONDAY, 9, 0), next)
    }

    @Test
    fun oneTimeAlarmAlreadyPastTodayRingsTomorrow() {
        val now = at(Calendar.MONDAY, 10, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0), now)
        assertEquals(at(Calendar.MONDAY, 9, 0, daysAhead = 1), next)
    }

    @Test
    fun oneTimeAlarmAtThisVeryMinuteRingsTomorrow() {
        val now = at(Calendar.MONDAY, 9, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0), now)
        assertEquals(at(Calendar.MONDAY, 9, 0, daysAhead = 1), next)
    }

    @Test
    fun repeatingAlarmLaterTodayRingsToday() {
        val now = at(Calendar.MONDAY, 8, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0, days = setOf(Calendar.MONDAY)), now)
        assertEquals(at(Calendar.MONDAY, 9, 0), next)
    }

    @Test
    fun repeatingAlarmOnADayThatIsNotTodayWaitsForThatDay() {
        val now = at(Calendar.MONDAY, 8, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0, days = setOf(Calendar.WEDNESDAY)), now)
        assertEquals(at(Calendar.MONDAY, 9, 0, daysAhead = 2), next)
    }

    @Test
    fun repeatingAlarmSkipsTheDaysThatAreNotSelected() {
        val now = at(Calendar.MONDAY, 10, 0)
        val next = Alarms.nextTrigger(
            alarm(hour = 9, minute = 0, days = setOf(Calendar.MONDAY, Calendar.FRIDAY)),
            now,
        )
        assertEquals(at(Calendar.MONDAY, 9, 0, daysAhead = 4), next)
    }

    @Test
    fun repeatingAlarmWhoseOnlyDayHasPassedWaitsAWeek() {
        val now = at(Calendar.MONDAY, 10, 0)
        val next = Alarms.nextTrigger(alarm(hour = 9, minute = 0, days = setOf(Calendar.MONDAY)), now)
        assertEquals(at(Calendar.MONDAY, 9, 0, daysAhead = 7), next)
    }

    @Test
    fun aDisabledAlarmHasNoNextTime() {
        val now = at(Calendar.MONDAY, 8, 0)
        assertNull(Alarms.nextTrigger(alarm(hour = 9, minute = 0, enabled = false), now))
        assertNull(
            Alarms.nextTrigger(
                alarm(hour = 9, minute = 0, days = setOf(Calendar.MONDAY), enabled = false),
                now,
            ),
        )
    }

    @Test
    fun aOneTimeAlarmMissedWhileThePhoneWasOffIsTurnedOff() {
        val set = alarm(hour = 7, minute = 0).copy(setAt = at(Calendar.MONDAY, 22, 0))
        val after = Alarms.restored(set, at(Calendar.TUESDAY, 7, 30), clockChanged = false)
        assertEquals(set.copy(enabled = false, missed = true), after)
        // Days later is the same: it never moves to another day.
        assertEquals(after, Alarms.restored(set, at(Calendar.FRIDAY, 6, 0), clockChanged = false))
    }

    @Test
    fun aOneTimeAlarmStillToComeIsKept() {
        val set = alarm(hour = 7, minute = 0).copy(setAt = at(Calendar.MONDAY, 22, 0))
        assertEquals(set, Alarms.restored(set, at(Calendar.TUESDAY, 6, 59), clockChanged = false))
    }

    @Test
    fun aRepeatingOrSwitchedOffAlarmIsNeverMarkedMissed() {
        val now = at(Calendar.TUESDAY, 7, 30)
        val setAt = at(Calendar.MONDAY, 22, 0)
        val repeating = alarm(hour = 7, minute = 0, days = setOf(Calendar.TUESDAY)).copy(setAt = setAt)
        assertEquals(repeating, Alarms.restored(repeating, now, clockChanged = false))
        val off = alarm(hour = 7, minute = 0, enabled = false).copy(setAt = setAt)
        assertEquals(off, Alarms.restored(off, now, clockChanged = false))
    }

    @Test
    fun aSnoozedOneTimeAlarmIsMissedOnlyWhenItsSnoozePassedToo() {
        val now = at(Calendar.TUESDAY, 7, 5)
        val set = alarm(hour = 7, minute = 0).copy(setAt = at(Calendar.MONDAY, 22, 0))
        val waiting = set.copy(snoozedUntil = now + 60_000L)
        assertEquals(waiting, Alarms.restored(waiting, now, clockChanged = false))
        val passed = set.copy(snoozedUntil = now - 60_000L)
        assertEquals(set.copy(enabled = false, missed = true), Alarms.restored(passed, now, clockChanged = false))
    }

    @Test
    fun aClockChangeOrAnOlderAlarmCountsFromNow() {
        val now = at(Calendar.TUESDAY, 7, 30)
        val set = alarm(hour = 7, minute = 0).copy(setAt = at(Calendar.MONDAY, 22, 0))
        assertEquals(set.copy(setAt = now), Alarms.restored(set, now, clockChanged = true))
        val older = alarm(hour = 7, minute = 0)
        assertEquals(older.copy(setAt = now), Alarms.restored(older, now, clockChanged = false))
    }
}
