package app.time.clock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stored alarms: writing them down and reading them back. */
class AlarmStoreJsonTest {

    @Test
    fun alarmsSurviveARoundTrip() {
        val alarms = listOf(
            Alarm(id = 1, hour = 7, minute = 30, label = "Work"),
            Alarm(id = 2, hour = 22, minute = 0, days = setOf(1, 7), vibrate = false, snooze = false),
        )
        assertEquals(alarms, decodeAlarms(encodeAlarms(alarms)))
    }

    @Test
    fun aMissedAlarmComesBackMissed() {
        val alarm = Alarm(id = 3, hour = 6, minute = 15, enabled = false, missed = true)
        val back = decodeAlarms(encodeAlarms(listOf(alarm))).single()
        assertTrue(back.missed)
        assertFalse(back.enabled)
    }

    @Test
    fun anAlarmSavedBeforeMissedExistedIsNotMissed() {
        val text = "[{\"id\":4,\"hour\":8,\"minute\":0,\"enabled\":true}]"
        val back = decodeAlarms(text).single()
        assertFalse(back.missed)
        assertTrue(back.enabled)
    }

    @Test
    fun theSavedTimesSurviveARoundTrip() {
        val alarm = Alarm(
            id = 6,
            hour = 7,
            minute = 0,
            snoozedUntil = 1_700_000_300_000,
            noteSwipedFor = 1_700_000_000_000,
            setAt = 1_699_990_000_000,
        )
        assertEquals(alarm, decodeAlarms(encodeAlarms(listOf(alarm))).single())
    }

    @Test
    fun theChosenSoundSurvivesARoundTrip() {
        val alarm = Alarm(id = 5, hour = 9, minute = 0, sound = "content://media/internal/audio/media/12")
        val back = decodeAlarms(encodeAlarms(listOf(alarm))).single()
        assertEquals("content://media/internal/audio/media/12", back.sound)
    }
}
