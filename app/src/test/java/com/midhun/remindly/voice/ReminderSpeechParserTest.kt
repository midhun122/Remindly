package com.midhun.remindly.voice

import com.midhun.remindly.data.Recurrence
import com.midhun.remindly.util.millisToDateTime
import com.midhun.remindly.util.toEpochMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderSpeechParserTest {

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 12, day, hour, minute)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun atDate(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun dailyExample() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to take medicine every day at 8 PM.", at(2, 10)
        )!!
        assertEquals("take medicine", parsed.title)
        assertEquals(Recurrence.Daily, parsed.recurrence)
        assertTrue(parsed.missing.isEmpty())
        // It is 10 AM on 2 Dec, so 8 PM is still ahead today.
        assertEquals(at(2, 20), parsed.triggerAtMillis)
    }

    @Test
    fun oneTimeTomorrowExample() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to call Dad tomorrow at 6 PM.", at(2, 10)
        )!!
        assertEquals("call Dad", parsed.title)
        assertEquals(Recurrence.None, parsed.recurrence)
        assertEquals(at(3, 18), parsed.triggerAtMillis)
        assertTrue(parsed.missing.isEmpty())
    }

    @Test
    fun weeklyExampleWithTwoDays() {
        // 2 Dec 2026 is a Wednesday, 7 Dec is a Monday.
        val parsed = ReminderSpeechParser.parse(
            "Remind me to study Java every Monday and Wednesday at 7 PM.", at(2, 10)
        )!!
        assertEquals("study Java", parsed.title)
        assertEquals(Recurrence.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)), parsed.recurrence)
        assertEquals(at(2, 19), parsed.triggerAtMillis)
        assertTrue(parsed.missing.isEmpty())
    }

    @Test
    fun weeklySkipsTodayWhenItsTimeHasPassed() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to study Java every Monday and Wednesday at 7 PM.", at(2, 20)
        )!!
        // Today's 7 PM has passed; Monday 7 Dec comes before Wednesday 9 Dec.
        assertEquals(at(7, 19), parsed.triggerAtMillis)
    }

    @Test
    fun monthlyExampleFlagsMissingTime() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to pay the electricity bill on the 15th of every month.", at(2, 10)
        )!!
        assertEquals("pay the electricity bill", parsed.title)
        assertEquals(Recurrence.Monthly(15), parsed.recurrence)
        assertEquals(listOf("time"), parsed.missing)
        assertEquals(15, millisToDateTime(parsed.triggerAtMillis).dayOfMonth)
    }

    @Test
    fun ambiguousTimeIsFlaggedNotGuessed() {
        val parsed = ReminderSpeechParser.parse("remind me to buy milk at 8", at(2, 10))!!
        assertEquals("buy milk", parsed.title)
        assertTrue("time (am or pm)" in parsed.missing)
    }

    @Test
    fun wordTimeAndNoRepeatAreUnderstood() {
        val parsed = ReminderSpeechParser.parse("Remind me to call Mum at eight pm", at(2, 10))!!
        assertEquals("call Mum", parsed.title)
        assertEquals(Recurrence.None, parsed.recurrence)
        assertEquals(at(2, 20), parsed.triggerAtMillis)
    }

    @Test
    fun missingInformationIsReportedInsteadOfInvented() {
        val parsed = ReminderSpeechParser.parse("remind me to drink water", at(2, 10))!!
        assertEquals("drink water", parsed.title)
        assertTrue(parsed.missing.containsAll(listOf("time", "date")))
        assertEquals(Recurrence.None, parsed.recurrence)
    }

    @Test
    fun emptySpeechIsNotParsed() {
        assertNull(ReminderSpeechParser.parse("   ", at(2, 10)))
    }

    @Test
    fun pastOneTimeWithoutExplicitDateMovesToTomorrow() {
        val parsed = ReminderSpeechParser.parse("Remind me to call Dad at 6 PM", at(2, 20))!!
        assertEquals(at(3, 18), parsed.triggerAtMillis)
    }

    @Test
    fun explicitMonthAndDayArePreserved() {
        val parsed = ReminderSpeechParser.parse("Remind me to file taxes on January 5 at 9 AM", at(2, 10))!!
        assertEquals("file taxes", parsed.title)
        assertEquals(Recurrence.None, parsed.recurrence)
        val date = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(1, date.monthValue)
        assertEquals(5, date.dayOfMonth)
        assertEquals(9, date.hour)
    }

    @Test
    fun parsedTimestampIsInTheFuture() {
        val now = at(2, 10)
        listOf(
            "Remind me to take medicine every day at 8 PM.",
            "Remind me to call Dad tomorrow at 6 PM.",
            "Remind me to study Java every Monday and Wednesday at 7 PM.",
            "Remind me to pay the electricity bill on the 15th of every month."
        ).forEach { sentence ->
            val parsed = ReminderSpeechParser.parse(sentence, now)!!
            assertTrue("$sentence produced a past time", parsed.triggerAtMillis > now)
            assertEquals(parsed.triggerAtMillis, millisToDateTime(parsed.triggerAtMillis).toEpochMillis())
        }
    }

    @Test
    fun indianDecimalTimeWithPmKeepsMinutes() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to take medicine every day at 8.30 pm", at(2, 10)
        )!!
        assertEquals("take medicine", parsed.title)
        val time = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(20, time.hour)
        assertEquals(30, time.minute)
        assertTrue(parsed.missing.isEmpty())
    }

    @Test
    fun spacedMeridiemIsUnderstood() {
        val parsed = ReminderSpeechParser.parse(
            "Remind me to call Dad at 6 p m tomorrow", at(2, 10)
        )!!
        assertEquals("call Dad", parsed.title)
        assertEquals(18, millisToDateTime(parsed.triggerAtMillis).hour)
        assertTrue("time (am or pm)" !in parsed.missing)
    }

    @Test
    fun eveningAndMorningQualifiersSetTheRightHalfOfTheDay() {
        val evening = ReminderSpeechParser.parse(
            "remind me to study java at 8 30 in the evening", at(2, 10)
        )!!
        assertEquals("study java", evening.title)
        assertEquals(20, millisToDateTime(evening.triggerAtMillis).hour)
        assertEquals(30, millisToDateTime(evening.triggerAtMillis).minute)

        val morning = ReminderSpeechParser.parse(
            "remind me to call Mum at 7 in the morning", at(2, 10)
        )!!
        assertEquals(7, millisToDateTime(morning.triggerAtMillis).hour)
    }

    @Test
    fun oclockWithoutQualifierIsFlaggedAsAmbiguous() {
        val parsed = ReminderSpeechParser.parse("remind me to call dad at 8 o'clock", at(2, 10))!!
        assertEquals("call dad", parsed.title)
        assertTrue("time (am or pm)" in parsed.missing)
    }

    @Test
    fun midnightNoonAndTwentyFourHourForms() {
        val midnight = ReminderSpeechParser.parse("call mum at 12 am tomorrow", at(2, 10))!!
        assertEquals(0, millisToDateTime(midnight.triggerAtMillis).hour)
        val noon = ReminderSpeechParser.parse("call mum at 12 pm tomorrow", at(2, 10))!!
        assertEquals(12, millisToDateTime(noon.triggerAtMillis).hour)
        val twentyFour = ReminderSpeechParser.parse("meeting at 20:15 hours tomorrow", at(2, 10))!!
        assertEquals("meeting", twentyFour.title)
        assertEquals(20, millisToDateTime(twentyFour.triggerAtMillis).hour)
        assertEquals(15, millisToDateTime(twentyFour.triggerAtMillis).minute)
    }

    @Test
    fun voiceCuesAndFillersDoNotLeakIntoTheTitle() {
        val messy = ReminderSpeechParser.parse(
            "ok google, please can you remind me to call Dad tomorrow at 6 pm okay thanks", at(2, 10)
        )!!
        assertEquals("call Dad", messy.title)
        val forgetful = ReminderSpeechParser.parse(
            "Don't forget to buy milk at 8 pm", at(2, 10)
        )!!
        assertEquals("buy milk", forgetful.title)
    }

    @Test
    fun apostrophesInTitlesArePreserved() {
        val parsed = ReminderSpeechParser.parse(
            "remind me to check dad's medicine at 9 pm", at(2, 10)
        )!!
        assertEquals("check dad's medicine", parsed.title)
    }

    @Test
    fun monthlyWithIndianTimeFormat() {
        val parsed = ReminderSpeechParser.parse(
            "pay the electricity bill on the 15th of every month at 7.30 pm", at(2, 10)
        )!!
        assertEquals("pay the electricity bill", parsed.title)
        assertEquals(Recurrence.Monthly(15), parsed.recurrence)
        assertEquals(19, millisToDateTime(parsed.triggerAtMillis).hour)
        assertEquals(30, millisToDateTime(parsed.triggerAtMillis).minute)
    }

    @Test
    fun candidateWithExplicitMeridiemWins() {
        val chosen = ReminderSpeechParser.parseCandidates(
            listOf("call dad tomorrow at 6", "call dad tomorrow at 6 pm"), at(2, 10)
        )!!
        assertEquals("call dad tomorrow at 6 pm", chosen.text)
        assertEquals(18, millisToDateTime(chosen.parsed.triggerAtMillis).hour)
        assertTrue(chosen.parsed.missing.isEmpty())
    }

    @Test
    fun dayBeforeMonthIsUnderstood() {
        val withThe = ReminderSpeechParser.parse(
            "remind me to pay bill on the 5th of December at 6 pm", at(2, 10)
        )!!
        assertEquals("pay bill", withThe.title)
        val date = millisToDateTime(withThe.triggerAtMillis)
        assertEquals(12, date.monthValue)
        assertEquals(5, date.dayOfMonth)
        assertEquals(18, date.hour)

        val withoutThe = ReminderSpeechParser.parse(
            "remind me to pay bill 5 December at 6 pm", at(2, 10)
        )!!
        assertEquals(5, millisToDateTime(withoutThe.triggerAtMillis).dayOfMonth)
        assertEquals("pay bill", withoutThe.title)
    }

    @Test
    fun dayAfterTomorrowIsUnderstood() {
        val parsed = ReminderSpeechParser.parse(
            "call dad the day after tomorrow at 6 pm", at(2, 10)
        )!!
        val date = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(4, date.dayOfMonth)
        assertEquals(18, date.hour)
        assertTrue("date" !in parsed.missing)
    }

    @Test
    fun spokenWeekdayBecomesOneTimeDate() {
        val monday = ReminderSpeechParser.parse("meet Ravi on Monday at 9 am", at(2, 10))!!
        val mondayDate = millisToDateTime(monday.triggerAtMillis)
        assertEquals(7, mondayDate.dayOfMonth)
        assertEquals(9, mondayDate.hour)

        // 2 Dec is a Wednesday and 9 AM has passed, so the next Wednesday is one week later.
        val wednesday = ReminderSpeechParser.parse("meet Ravi on Wednesday at 9 am", at(2, 10))!!
        assertEquals(9, millisToDateTime(wednesday.triggerAtMillis).dayOfMonth)
    }

    @Test
    fun todayWithPastTimeRollsToTomorrowNotNextMonth() {
        val parsed = ReminderSpeechParser.parse("call dad today at 6 pm", at(2, 20))!!
        val date = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(12, date.monthValue)
        assertEquals(3, date.dayOfMonth)
        assertEquals(18, date.hour)
    }

    @Test
    fun namedDayWithPastTimeRollsToTomorrow() {
        val now = atDate(2027, 1, 5, 10, 0)
        val parsed = ReminderSpeechParser.parse("file taxes on January 5 at 9 am", now)!!
        val date = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(1, date.monthValue)
        assertEquals(6, date.dayOfMonth)
        assertEquals(9, date.hour)
    }

    @Test
    fun candidateWithExplicitDateWins() {
        val chosen = ReminderSpeechParser.parseCandidates(
            listOf("call dad at 6 pm", "call dad tomorrow at 6 pm"), at(2, 10)
        )!!
        assertEquals("call dad tomorrow at 6 pm", chosen.text)
        val date = millisToDateTime(chosen.parsed.triggerAtMillis)
        assertEquals(3, date.dayOfMonth)
        assertEquals(18, date.hour)
    }

    @Test
    fun spokenOnDoesNotLeakIntoTheTitle() {
        val parsed = ReminderSpeechParser.parse(
            "pay my electricity bill on 26 December 10 a.m.", at(2, 10)
        )!!
        assertEquals("pay my electricity bill", parsed.title)
        val date = millisToDateTime(parsed.triggerAtMillis)
        assertEquals(12, date.monthValue)
        assertEquals(26, date.dayOfMonth)
        assertEquals(10, date.hour)
        assertTrue(parsed.missing.isEmpty())
    }

    @Test
    fun spokenWillDoesNotLeakIntoTheTitle() {
        val iWill = ReminderSpeechParser.parse(
            "I will pay my electricity bill on 26 December at 10 am", at(2, 10)
        )!!
        assertEquals("pay my electricity bill", iWill.title)

        val willYou = ReminderSpeechParser.parse(
            "will you remind me to pay my electricity bill on 26 December at 10 am", at(2, 10)
        )!!
        assertEquals("pay my electricity bill", willYou.title)
    }

    @Test
    fun danglingWordsAfterDateRemovalAreCleaned() {
        val parsed = ReminderSpeechParser.parse(
            "remind me to call dad on tomorrow at 6 pm will", at(2, 10)
        )!!
        assertEquals("call dad", parsed.title)
        assertEquals(18, millisToDateTime(parsed.triggerAtMillis).hour)
    }
}
