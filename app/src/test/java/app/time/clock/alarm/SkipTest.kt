package app.time.clock.alarm

import app.time.clock.data.Alarm
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

/** Skipping one ring of a repeating alarm: "Skip next" and "Dismiss now". */
class SkipTest {

    /** Monday 1 June 2026 at [hour]:[minute]. */
    private fun monday(hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, Calendar.JUNE, 1, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val day = 24 * 60 * 60 * 1_000L

    private val everyDay = Alarm(id = 1, hour = 7, minute = 0, days = (1..7).toSet())

    @Test
    fun withoutASkipTheNextRingIsTheFirst() {
        assertEquals(monday(7), Alarms.nextTrigger(everyDay, monday(6)))
    }

    @Test
    fun aSkippedRingIsPassedOver() {
        val skipped = everyDay.copy(skipAt = monday(7))
        assertEquals(monday(7) + day, Alarms.nextTrigger(skipped, monday(6)))
    }

    @Test
    fun anOldSkipChangesNothing() {
        // Yesterday's skip: today's ring goes ahead.
        val old = everyDay.copy(skipAt = monday(7) - day)
        assertEquals(monday(7), Alarms.nextTrigger(old, monday(6)))
    }

    @Test
    fun afterTheSkippedTimeTheRingsGoOn() {
        val skipped = everyDay.copy(skipAt = monday(7))
        assertEquals(monday(7) + day, Alarms.nextTrigger(skipped, monday(8)))
    }

    @Test
    fun theSkipSurvivesASaveAndLoad() {
        val skipped = everyDay.copy(skipAt = monday(7))
        val loaded = app.time.clock.data.decodeAlarms(app.time.clock.data.encodeAlarms(listOf(skipped))).single()
        assertEquals(monday(7), loaded.skipAt)
    }
}
