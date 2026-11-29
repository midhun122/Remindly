package com.midhun.remindly.data

import java.time.DayOfWeek

/**
 * How a reminder repeats. Each variant carries only the data it needs, so new kinds can be added
 * later without changing [Reminder] or the storage format for existing reminders.
 *
 * This is data only: working out the next occurrence is a separate step.
 */
sealed interface Recurrence {
    /** A one-time reminder. This is the default and what older saved reminders become. */
    data object None : Recurrence

    /** Repeats every day at the same time. */
    data object Daily : Recurrence

    /** Repeats on selected days of the week. */
    data class Weekly(val daysOfWeek: Set<DayOfWeek>) : Recurrence

    /** Repeats on a day of the month, from 1 to 31. */
    data class Monthly(val dayOfMonth: Int) : Recurrence {
        init {
            require(dayOfMonth in 1..31) { "dayOfMonth must be between 1 and 31" }
        }
    }
}
