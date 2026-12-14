package app.time.clock.api

import app.time.clock.alarm.Alarms
import app.time.clock.data.Alarm

/**
 * The decisions behind the requests that voice assistants and other apps send, kept apart from
 * Android so they can be tested without a phone. [ApiActivity] reads the request and acts on
 * what these return.
 */

/** The longest timer another app may start: one day, as Android's own clock app allows. */
const val MAX_TIMER_SECONDS = 24 * 60 * 60

/**
 * The hour on a 24-hour clock. Android lets the caller send 7 with "PM" instead of 19; null
 * [isPm] means the hour is already on a 24-hour clock. Null when the hour cannot be a time.
 */
fun to24Hour(hour: Int, isPm: Boolean?): Int? = when {
    isPm == null -> hour.takeIf { it in 0..23 }
    hour !in 0..12 -> if (hour in 13..23 && isPm) hour else null
    isPm -> if (hour == 12) 12 else hour + 12
    else -> if (hour == 12) 0 else hour
}

/** A timer's length from the seconds in the request, or null when it is out of range. */
fun timerMillis(seconds: Int): Long? =
    seconds.takeIf { it in 1..MAX_TIMER_SECONDS }?.let { it * 1_000L }

/** The days of a request, keeping only real days of the week (Sunday = 1 … Saturday = 7). */
fun requestDays(days: List<Int>?): Set<Int> = days.orEmpty().filter { it in 1..7 }.toSet()

/**
 * The alarm that already says the same as the request: same time, days and label. Asking twice
 * for the same alarm turns that one on instead of adding a copy.
 */
fun sameAlarm(alarms: List<Alarm>, hour: Int, minute: Int, days: Set<Int>, label: String): Alarm? =
    alarms.firstOrNull {
        it.hour == hour && it.minute == minute && it.days == days && it.label.equals(label.trim(), ignoreCase = true)
    }

/** Which alarms a request to turn alarms off means. */
sealed interface DismissQuery {
    /** Every alarm at this time. */
    data class AtTime(val hour: Int, val minute: Int) : DismissQuery

    /** Every alarm whose label holds this text. */
    data class WithLabel(val text: String) : DismissQuery

    /** The one alarm that rings soonest. */
    data object Next : DismissQuery

    /** Every alarm that is on. */
    data object All : DismissQuery
}

/** The alarms that are on and match [query], at [now]. Alarms that are off are never touched. */
fun alarmsToDismiss(alarms: List<Alarm>, query: DismissQuery, now: Long): List<Alarm> {
    val on = alarms.filter { it.enabled }
    return when (query) {
        is DismissQuery.AtTime -> on.filter { it.hour == query.hour && it.minute == query.minute }
        is DismissQuery.WithLabel ->
            if (query.text.isBlank()) emptyList()
            else on.filter { it.label.contains(query.text.trim(), ignoreCase = true) }
        DismissQuery.Next -> listOfNotNull(on.minByOrNull { Alarms.nextTrigger(it, now) ?: Long.MAX_VALUE })
        DismissQuery.All -> on
    }
}
