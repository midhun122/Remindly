package com.midhun.remindly.data

import java.util.UUID

/** How a reminder gets your attention. */
enum class ReminderMode {
    /** Rings like an alarm and opens over the lock screen. */
    ALARM,

    /** A normal notification banner with sound and vibration. */
    NOTIFICATION
}

/**
 * One reminder. The time is a real timestamp (milliseconds since 1970, UTC) so it can be
 * sorted, compared and handed to AlarmManager. Display text is built from it.
 */
data class Reminder(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val triggerAtMillis: Long,
    val completed: Boolean = false,
    val mode: ReminderMode = ReminderMode.ALARM,
    /**
     * End of the silent grace period after the user pressed Silence. While this is in the future
     * the reminder stays out of Missed, and the notification stays silent. Null = no grace period.
     */
    val silencedUntilMillis: Long? = null,
    /** How this reminder repeats. Defaults to a one-time reminder. */
    val recurrence: Recurrence = Recurrence.None
)
