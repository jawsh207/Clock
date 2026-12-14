package app.time.clock.api

import app.time.clock.data.Alarm
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How requests from voice assistants and other apps are read: hours, lengths, days and matches. */
class RequestsTest {

    private fun alarm(
        id: Long,
        hour: Int,
        minute: Int,
        days: Set<Int> = emptySet(),
        enabled: Boolean = true,
        label: String = "",
    ) = Alarm(id = id, hour = hour, minute = minute, days = days, enabled = enabled, label = label)

    /** A time today, so the tests do not depend on the date. */
    private fun today(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun hourOnA24HourClockIsKept() {
        assertEquals(19, to24Hour(19, null))
        assertEquals(0, to24Hour(0, null))
        assertNull(to24Hour(24, null))
        assertNull(to24Hour(-1, null))
    }

    @Test
    fun amAndPmBecomeA24HourClock() {
        assertEquals(19, to24Hour(7, isPm = true))
        assertEquals(7, to24Hour(7, isPm = false))
        assertEquals(12, to24Hour(12, isPm = true))
        assertEquals(0, to24Hour(12, isPm = false))
        // An assistant that sends 19 with "PM" still means 19.
        assertEquals(19, to24Hour(19, isPm = true))
        assertNull(to24Hour(19, isPm = false))
    }

    @Test
    fun timerLengthMustBeBetweenASecondAndADay() {
        assertEquals(300_000L, timerMillis(300))
        assertEquals(86_400_000L, timerMillis(MAX_TIMER_SECONDS))
        assertNull(timerMillis(0))
        assertNull(timerMillis(MAX_TIMER_SECONDS + 1))
    }

    @Test
    fun requestDaysKeepOnlyRealDays() {
        assertEquals(setOf(2, 4), requestDays(listOf(2, 4, 9, 0, 4)))
        assertEquals(emptySet<Int>(), requestDays(null))
    }

    @Test
    fun sameAlarmIsFoundAndNotAddedTwice() {
        val alarms = listOf(alarm(1, 7, 0, label = "Gym"), alarm(2, 7, 0, days = setOf(2)))
        assertEquals(1L, sameAlarm(alarms, 7, 0, emptySet(), " gym ")?.id)
        assertEquals(2L, sameAlarm(alarms, 7, 0, setOf(2), "")?.id)
        assertNull(sameAlarm(alarms, 7, 30, emptySet(), "Gym"))
    }

    @Test
    fun dismissByTimeTouchesOnlyAlarmsThatAreOn() {
        val alarms = listOf(alarm(1, 7, 0), alarm(2, 7, 0, enabled = false), alarm(3, 8, 0))
        val found = alarmsToDismiss(alarms, DismissQuery.AtTime(7, 0), today(6, 0))
        assertEquals(listOf(1L), found.map { it.id })
    }

    @Test
    fun dismissByLabelMatchesPartOfTheLabel() {
        val alarms = listOf(alarm(1, 7, 0, label = "Morning gym"), alarm(2, 9, 0, label = "Work"))
        assertEquals(listOf(1L), alarmsToDismiss(alarms, DismissQuery.WithLabel("GYM"), today(6, 0)).map { it.id })
        assertEquals(emptyList<Long>(), alarmsToDismiss(alarms, DismissQuery.WithLabel(" "), today(6, 0)).map { it.id })
    }

    @Test
    fun dismissNextPicksTheSoonestAlarm() {
        val alarms = listOf(alarm(1, 9, 0), alarm(2, 7, 0), alarm(3, 8, 0, enabled = false))
        // At 7:30 the 7:00 alarm is tomorrow, so 9:00 rings first.
        assertEquals(listOf(1L), alarmsToDismiss(alarms, DismissQuery.Next, today(7, 30)).map { it.id })
    }

    @Test
    fun dismissAllTakesEveryAlarmThatIsOn() {
        val alarms = listOf(alarm(1, 9, 0), alarm(2, 7, 0, enabled = false), alarm(3, 8, 0))
        assertEquals(listOf(1L, 3L), alarmsToDismiss(alarms, DismissQuery.All, today(6, 0)).map { it.id })
    }
}
