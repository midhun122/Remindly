package com.midhun.remindly

import com.midhun.remindly.data.Recurrence
import com.midhun.remindly.data.nextOccurrence
import com.midhun.remindly.data.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class RecurrenceCalculationTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun reminder(triggerAtMillis: Long, recurrence: Recurrence) =
        Reminder(title = "Test", triggerAtMillis = triggerAtMillis, recurrence = recurrence)

    @Test
    fun noRepeatDoesNotCalculateAnotherOccurrence() {
        val reminder = reminder(at(2026, 1, 10, 9, 30), Recurrence.None)
        assertNull(reminder.nextOccurrence(at(2026, 1, 12, 10, 0)))
    }

    @Test
    fun dailyUsesFollowingDayAndKeepsTime() {
        val reminder = reminder(at(2026, 1, 10, 9, 30), Recurrence.Daily)
        assertEquals(at(2026, 1, 13, 9, 30), reminder.nextOccurrence(at(2026, 1, 12, 10, 0)))
    }

    @Test
    fun dailyBeforeFirstOccurrenceReturnsOriginalTime() {
        val reminder = reminder(at(2026, 1, 10, 9, 30), Recurrence.Daily)
        assertEquals(at(2026, 1, 10, 9, 30), reminder.nextOccurrence(at(2026, 1, 9, 8, 0)))
    }

    @Test
    fun dailyAtTheExactTimeDoesNotReturnTheSameOccurrence() {
        val reminder = reminder(at(2026, 1, 10, 9, 30), Recurrence.Daily)
        assertEquals(at(2026, 1, 11, 9, 30), reminder.nextOccurrence(at(2026, 1, 10, 9, 30)))
    }

    @Test
    fun weeklySingleDaySkipsToTheNextWeek() {
        val reminder = reminder(at(2026, 1, 5, 8, 0), Recurrence.Weekly(setOf(DayOfWeek.MONDAY)))
        assertEquals(at(2026, 1, 12, 8, 0), reminder.nextOccurrence(at(2026, 1, 7, 12, 0)))
    }

    @Test
    fun weeklyTodayButTimeAlreadyPassedGoesToNextWeek() {
        val reminder = reminder(at(2026, 1, 5, 8, 0), Recurrence.Weekly(setOf(DayOfWeek.MONDAY)))
        assertEquals(at(2026, 1, 12, 8, 0), reminder.nextOccurrence(at(2026, 1, 5, 9, 0)))
    }

    @Test
    fun weeklyMultipleDaysPicksTheNearestSelectedDay() {
        // 5 Jan 2026 is a Monday, 7 Jan Wednesday, 9 Jan Friday, 14 Jan the next Wednesday.
        val reminder = reminder(
            at(2026, 1, 7, 8, 0),
            Recurrence.Weekly(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))
        )
        assertEquals(at(2026, 1, 7, 8, 0), reminder.nextOccurrence(at(2026, 1, 5, 10, 0)))
        assertEquals(at(2026, 1, 9, 8, 0), reminder.nextOccurrence(at(2026, 1, 7, 9, 0)))
        assertEquals(at(2026, 1, 14, 8, 0), reminder.nextOccurrence(at(2026, 1, 9, 9, 0)))
    }

    @Test
    fun weeklyWithNoSelectedDaysHasNoOccurrence() {
        val reminder = reminder(at(2026, 1, 5, 8, 0), Recurrence.Weekly(emptySet()))
        assertNull(reminder.nextOccurrence(at(2026, 1, 7, 10, 0)))
    }

    @Test
    fun monthlyUsesTheSelectedDayAndKeepsTime() {
        val reminder = reminder(at(2026, 1, 15, 7, 0), Recurrence.Monthly(15))
        assertEquals(at(2026, 2, 15, 7, 0), reminder.nextOccurrence(at(2026, 1, 20, 12, 0)))
        assertEquals(at(2026, 1, 15, 7, 0), reminder.nextOccurrence(at(2026, 1, 10, 12, 0)))
    }

    @Test
    fun monthlyMonthEndClampsWithoutDrifting() {
        // 31 Jan 2026 -> 28 Feb -> 31 Mar: every month is computed from the configured day.
        val reminder = reminder(at(2026, 1, 31, 6, 0), Recurrence.Monthly(31))
        assertEquals(at(2026, 2, 28, 6, 0), reminder.nextOccurrence(at(2026, 2, 1, 0, 0)))
        assertEquals(at(2026, 3, 31, 6, 0), reminder.nextOccurrence(at(2026, 2, 28, 7, 0)))
    }

    @Test
    fun monthlyClampsDay30InFebruary() {
        val reminder = reminder(at(2026, 1, 30, 5, 0), Recurrence.Monthly(30))
        assertEquals(at(2026, 2, 28, 5, 0), reminder.nextOccurrence(at(2026, 2, 1, 0, 0)))
    }

    @Test
    fun monthlyUsesFebruary29InALeapYear() {
        val reminder = reminder(at(2024, 1, 31, 6, 0), Recurrence.Monthly(31))
        assertEquals(at(2024, 2, 29, 6, 0), reminder.nextOccurrence(at(2024, 2, 1, 0, 0)))
    }

    @Test
    fun monthlyPreservesAnUnusualTimeOfDay() {
        val reminder = reminder(at(2026, 4, 10, 23, 47), Recurrence.Monthly(10))
        assertEquals(at(2026, 5, 10, 23, 47), reminder.nextOccurrence(at(2026, 4, 20, 0, 0)))
    }
}
