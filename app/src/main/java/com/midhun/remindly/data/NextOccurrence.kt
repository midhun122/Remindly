package com.midhun.remindly.data

import com.midhun.remindly.util.millisToDateTime
import com.midhun.remindly.util.toEpochMillis
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Calculates when a repeating reminder should next fire. Pure calculation only: it does not
 * schedule alarms or change the reminder, so callers stay in control of what to do with the result.
 *
 * The time of day always comes from the reminder's original timestamp. The search starts at the
 * later of that date and the date of [afterMillis], and an occurrence is only returned when it is
 * strictly after [afterMillis]. That way the current occurrence is never returned twice, and a
 * selected weekday is skipped when its time has already passed today.
 */
fun Reminder.nextOccurrence(afterMillis: Long = System.currentTimeMillis()): Long? {
    val original = millisToDateTime(triggerAtMillis)
    val time = original.toLocalTime()
    val searchFrom = maxOf(original.toLocalDate(), millisToDateTime(afterMillis).toLocalDate())

    return when (val repeat = recurrence) {
        Recurrence.None -> null
        Recurrence.Daily -> nextDaily(searchFrom, time, afterMillis)
        is Recurrence.Weekly -> nextWeekly(searchFrom, time, afterMillis, repeat.daysOfWeek)
        is Recurrence.Monthly -> nextMonthly(searchFrom, time, afterMillis, repeat.dayOfMonth)
    }
}

private fun nextDaily(searchFrom: LocalDate, time: LocalTime, afterMillis: Long): Long {
    var date = searchFrom
    while (true) {
        val candidate = date.atTime(time).toEpochMillis()
        if (candidate > afterMillis) return candidate
        date = date.plusDays(1)
    }
}

private fun nextWeekly(
    searchFrom: LocalDate,
    time: LocalTime,
    afterMillis: Long,
    daysOfWeek: Set<DayOfWeek>
): Long? {
    if (daysOfWeek.isEmpty()) return null
    // Today plus the next seven days: eight checks are needed when today is selected but its
    // time has passed, because the same weekday then falls exactly seven days later.
    var date = searchFrom
    repeat(8) {
        if (date.dayOfWeek in daysOfWeek) {
            val candidate = date.atTime(time).toEpochMillis()
            if (candidate > afterMillis) return candidate
        }
        date = date.plusDays(1)
    }
    return null
}

private fun nextMonthly(
    searchFrom: LocalDate,
    time: LocalTime,
    afterMillis: Long,
    dayOfMonth: Int
): Long {
    var month = YearMonth.from(searchFrom)
    while (true) {
        // Clamp to the last day of short months, always starting from the configured day so the
        // schedule does not drift: the 31st gives Jan 31 -> Feb 28 -> Mar 31.
        val day = minOf(dayOfMonth, month.lengthOfMonth())
        val candidate = month.atDay(day).atTime(time).toEpochMillis()
        if (candidate > afterMillis) return candidate
        month = month.plusMonths(1)
    }
}
