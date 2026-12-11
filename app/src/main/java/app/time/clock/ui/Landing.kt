package app.time.clock.ui

import app.time.clock.data.TimerPreset

/** What a search result opens: the tab it lives on, and the item to show there. */
sealed interface Landing {
    data class OnAlarm(val id: Long) : Landing
    data class OnTimer(val id: Long) : Landing
    data class OnPreset(val preset: TimerPreset) : Landing
}
