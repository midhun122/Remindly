package com.midhun.remindly.voice

import com.midhun.remindly.data.Recurrence
import com.midhun.remindly.data.Reminder
import com.midhun.remindly.data.nextOccurrence
import com.midhun.remindly.util.millisToDateTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** What was understood from one spoken sentence. */
data class ParsedReminder(
    val title: String,
    val triggerAtMillis: Long,
    val recurrence: Recurrence,
    val missing: List<String> = emptyList()
)

/** The transcript that produced a result, so the sheet can show and let the user edit it. */
data class ParsedChoice(val text: String, val parsed: ParsedReminder)

/**
 * Turns a dictated sentence into editable reminder fields. Deliberately rule-based: it handles the
 * phrasings Remindly is designed for, normalises the time formats common in Indian English, and
 * leaves anything unclear to the user instead of guessing.
 */
object ReminderSpeechParser {

    private val ignoreCase = RegexOption.IGNORE_CASE
    private val voiceCues = Regex(
        "^(?:(?:please|kindly|hey|ok|okay)\\s+)?" +
            "(?:(?:google|siri|alexa)\\s+)?" +
            "(?:(?:can|could|would|will|shall)\\s+you\\s+)?" +
            "(?:(?:just|simply)\\s+)?" +
            "(?:(?:i\\s+(?:will|shall)\\s+))?" +
            "(?:(?:i\\s+(?:want|need|would\\s+like)\\s+to)\\s+)?" +
            "(?:(?:i\\s+(?:want|need)\\s+you\\s+to)\\s+)?" +
            "(?:i'll\\s+)?",
        ignoreCase
    )
    private val actionLead = Regex(
        "^(?:remind\\s+me\\s+to(?:\\s+|$)|remind\\s+me\\s+|remind\\s+|" +
            "(?:set|create)\\s+(?:a\\s+)?reminder\\s+(?:to\\s+)?|" +
            "remember\\s+to\\s+|don't\\s+forget\\s+to\\s+|make\\s+sure\\s+to\\s+)",
        ignoreCase
    )
    private val daily = Regex("\\b(?:every\\s+(?:single\\s+)?day|each\\s+day|daily)\\b", ignoreCase)
    private val monthly = Regex(
        "\\b(?:on\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)?\\s+of\\s+every\\s+month|" +
            "every\\s+month\\s+on\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)?|" +
            "monthly\\s+on\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)?)\\b", ignoreCase
    )
    private val weeklyPhrase = Regex(
        "\\b(?:every|weekly\\s+on)\\s+([a-z,,\\s&]+?)(?=\\s+(?:at|on|from|until)\\b|$)", ignoreCase
    )
    private val timeWithAt = Regex(
        "\\bat\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(?:o'clock|oclock|hours?)?\\s*(am|pm)?" +
            "\\s*(?:in\\s+the\\s+(morning|afternoon|evening|night))?",
        ignoreCase
    )
    private val timeWithMeridiem = Regex("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b", ignoreCase)
    private val timeWithQualifier = Regex(
        "\\b(\\d{1,2})(?::(\\d{2}))?\\s+in\\s+the\\s+(morning|afternoon|evening|night)\\b",
        ignoreCase
    )
    private val wordTime = Regex(
        "\\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|noon|midnight)\\b" +
            "\\s*(am|pm)?\\s*(?:in\\s+the\\s+(morning|afternoon|evening|night))?",
        ignoreCase
    )
    private val dayAfterTomorrow = Regex(
        "(?:\\bon\\s+)?\\b(?:the\\s+)?day\\s+after\\s+tomorrow\\b", ignoreCase
    )
    private val relativeDay = Regex("(?:\\bon\\s+)?\\b(tomorrow|today|tonight)\\b", ignoreCase)
    private val monthDay = Regex(
        "(?:\\bon\\s+)?\\b(january|february|march|april|may|june|july|august|september|october|november|december|" +
            "jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\s+(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\b",
        ignoreCase
    )
    // "on the 5th of January" / "5 January" are as common as "January 5".
    private val dayFirstMonth = Regex(
        "(?:\\bon\\s+)?(?:\\bthe\\s+)?\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(january|february|march|april|may|june|july|" +
            "august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\b",
        ignoreCase
    )
    private val weekDayPhrase = Regex(
        "\\b(?:on|next|this|coming)\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
        ignoreCase
    )
    private val ordinalDay = Regex("\\bon\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b", ignoreCase)
    private val trailingFillers = Regex(
        "\\s+(?:please|kindly|thanks|thank\\s+you|okay|ok|yeah|yep|right|actually|so|anyway|um|uh|er|" +
            "on|at|for|to|in|by|with|from|and|then|will|would|shall|you|i)\\s*[.!]*$",
        ignoreCase
    )
    private val inlineFillers = Regex("\\b(?:um|uh|er)\\b\\s*", ignoreCase)

    private val weekdayNames = DayOfWeek.entries.associateBy { it.name.lowercase(Locale.ENGLISH) }
    private val monthNumbers = listOf(
        "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6,
        "july" to 7, "august" to 8, "september" to 9, "october" to 10, "november" to 11,
        "december" to 12
    ).toMap() + listOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12
    )
    private val hourWords = listOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "noon" to 12, "midnight" to 0
    ).toMap()

    /** Returns null only when there is nothing recognisable in the transcript. */
    fun parse(text: String, nowMillis: Long): ParsedReminder? {
        val cleaned = normalizeSpeech(text)
        if (cleaned.isBlank()) return null

        var remainder = cleaned
        repeat(3) {
            val before = remainder
            remainder = voiceCues.replace(remainder, "").trim()
            remainder = actionLead.replace(remainder, "").trim()
            if (remainder == before) return@repeat
        }

        val missing = mutableListOf<String>()
        val nowDateTime = millisToDateTime(nowMillis)
        val today = nowDateTime.toLocalDate()

        // Repeat first: those phrases also contain day numbers the date parser must not steal.
        var recurrence: Recurrence = Recurrence.None
        val monthlyMatch = monthly.find(remainder)
        val weeklyDays = weeklyPhrase.find(remainder)?.let { daysIn(it.groupValues[1]) }
        val isDaily = daily.containsMatchIn(remainder)

        when {
            monthlyMatch != null -> {
                val day = monthlyMatch.groupValues.drop(1).first { it.isNotBlank() }.toInt()
                recurrence = if (day in 1..31) Recurrence.Monthly(day) else Recurrence.None
                if (day !in 1..31) missing += "repeat day"
                remainder = remainder.replace(monthlyMatch.value, " ")
            }
            !weeklyDays.isNullOrEmpty() -> {
                recurrence = Recurrence.Weekly(weeklyDays)
                remainder = remainder.replace(weeklyPhrase, " ")
            }
            isDaily -> {
                recurrence = Recurrence.Daily
                remainder = remainder.replace(daily, " ")
            }
        }

        val afterTomorrow = dayAfterTomorrow.find(remainder)
        val datePhrase = relativeDay.find(remainder)
        val tonight = datePhrase?.groupValues?.get(1)?.equals("tonight", ignoreCase = true) == true
        val namedDay = monthDay.find(remainder)
        val dayFirst = dayFirstMonth.find(remainder)
        val weekDay = weekDayPhrase.find(remainder)
        val ordinal = ordinalDay.find(remainder)
        var date: LocalDate = today
        var dateKind = DateKind.NONE
        when {
            afterTomorrow != null -> {
                date = today.plusDays(2)
                dateKind = DateKind.RELATIVE
                remainder = remainder.replace(afterTomorrow.value, " ")
            }
            datePhrase != null -> {
                date = when (datePhrase.groupValues[1].lowercase(Locale.ENGLISH)) {
                    "tomorrow" -> today.plusDays(1)
                    else -> today
                }
                dateKind = DateKind.RELATIVE
                remainder = remainder.replace(datePhrase.value, " ")
            }
            weekDay != null -> {
                val target = weekdayNames[weekDay.groupValues[1].lowercase(Locale.ENGLISH)]
                if (target != null) {
                    var candidate = today
                    while (candidate.dayOfWeek != target) candidate = candidate.plusDays(1)
                    date = candidate
                    dateKind = DateKind.WEEKDAY
                } else {
                    missing += "date"
                }
                remainder = remainder.replace(weekDay.value, " ")
            }
            // Day-before-month first: "26 December 10 am" must not be read as "December 10".
            dayFirst != null -> {
                val day = dayFirst.groupValues[1].toInt()
                val month = monthNumbers[dayFirst.groupValues[2].lowercase(Locale.ENGLISH)]
                if (month != null && day in 1..31) {
                    val candidate = LocalDate.of(today.year, month, day)
                    date = if (candidate < today) candidate.plusYears(1) else candidate
                    dateKind = DateKind.MONTH_DAY
                } else {
                    missing += "date"
                }
                remainder = remainder.replace(dayFirst.value, " ")
            }
            namedDay != null -> {
                val month = monthNumbers[namedDay.groupValues[1].lowercase(Locale.ENGLISH)]
                val day = namedDay.groupValues[2].toInt()
                if (month != null && day in 1..31) {
                    val candidate = LocalDate.of(today.year, month, day)
                    date = if (candidate < today) candidate.plusYears(1) else candidate
                    dateKind = DateKind.MONTH_DAY
                } else {
                    missing += "date"
                }
                remainder = remainder.replace(namedDay.value, " ")
            }
            ordinal != null -> {
                val day = ordinal.groupValues[1].toInt()
                if (day in 1..31) {
                    val candidate = LocalDate.of(today.year, today.month, day)
                    date = if (candidate < today) candidate.plusMonths(1) else candidate
                    dateKind = DateKind.ORDINAL
                } else {
                    missing += "date"
                }
                remainder = remainder.replace(ordinal.value, " ")
            }
        }

        val time = extractTime(remainder, tonight)
        if (time != null) {
            // Remove the whole time phrase, including "30", "pm" or "in the evening", so none of
            // it is left in the title the user reviews.
            remainder = remainder.replace(Regex(time.match, ignoreCase), " ")
            if (time.ambiguous) missing += "time (am or pm)"
        } else {
            missing += "time"
        }

        var title = remainder.replace(inlineFillers, "")
            .replace(
                Regex("^(?:to|and|then|on|at|for|will|would|shall|you|i|please|kindly|just)\\s+", ignoreCase),
                ""
            )
        repeat(3) {
            title = trailingFillers.replace(title, "").trim()
        }
        title = title.replace(Regex("\\s+"), " ").trim().trimEnd('.', '!')
        if (title.isBlank()) missing += "title"
        // A one-time reminder with no spoken date gets the next sensible date, but it is flagged.
        if (dateKind == DateKind.NONE && recurrence == Recurrence.None) missing += "date"

        val localTime = time?.value ?: (nowDateTime.plusHours(1).withMinute(0)).toLocalTime()
        var base = date.atTime(localTime)
        if (tonight && time == null) base = date.atTime(20, 0)

        val baseMillis = base.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val trigger = when {
            recurrence != Recurrence.None -> Reminder(
                title = title,
                triggerAtMillis = baseMillis,
                recurrence = recurrence
            ).nextOccurrence(nowMillis) ?: baseMillis
            baseMillis <= nowMillis -> {
                // Roll forward in the unit the speaker actually used: "today at 6pm" goes to
                // tomorrow, "on Monday" to next week, "on the 15th" to the next month.
                val moved = when (dateKind) {
                    DateKind.ORDINAL -> base.plusMonths(1)
                    DateKind.WEEKDAY -> base.plusWeeks(1)
                    else -> base.plusDays(1)
                }
                moved.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
            else -> baseMillis
        }

        return ParsedReminder(title, trigger, recurrence, missing.distinct())
    }

    /**
     * Picks the most usable transcript from the recognizer's alternatives. Accented speech often
     * produces several near-identical sentences; the one with a clear time and the fewest gaps wins.
     */
    fun parseCandidates(candidates: List<String>, nowMillis: Long): ParsedChoice? =
        candidates.mapNotNull { text -> parse(text, nowMillis)?.let { ParsedChoice(text, it) } }
            .maxByOrNull { score(it.parsed) }

    private fun score(parsed: ParsedReminder): Int {
        var points = 0
        if (parsed.title.isNotBlank()) points += 20
        if ("time" !in parsed.missing && "time (am or pm)" !in parsed.missing) points += 40
        if ("date" !in parsed.missing) points += 30
        if (parsed.recurrence != Recurrence.None) points += 5
        return points - parsed.missing.size * 5
    }

    /** Normalises the time formats common in Indian English before any matching happens. */
    private fun normalizeSpeech(text: String): String {
        var s = text.replace("’", "'").replace("‘", "'")
        s = s.replace(Regex("\\bp\\s*[.\\s]?\\s*m\\b", ignoreCase), "pm")
        s = s.replace(Regex("\\ba\\s*[.\\s]?\\s*m\\b", ignoreCase), "am")
        s = s.replace(Regex("\\bo\\s*'?\\s*clock\\b", ignoreCase), "oclock")
        // 8.30 / 8 30 -> 8:30. The old code dropped the dot and lost the minutes.
        s = s.replace(Regex("\\b(\\d{1,2})[.\\s](\\d{2})\\b"), "$1:$2")
        s = s.replace(Regex("[^A-Za-z0-9:'\\s]"), " ")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** How the date was spoken, so a past time rolls forward the right way. */
    private enum class DateKind { NONE, RELATIVE, MONTH_DAY, ORDINAL, WEEKDAY }

    private data class ExtractedTime(
        val value: LocalTime,
        val match: String,
        val ambiguous: Boolean = false
    )

    private fun extractTime(text: String, isTonight: Boolean): ExtractedTime? {
        timeWithAt.find(text)?.let { m ->
            val hour = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            return timeFrom(
                hour, minute, m.groupValues[3], m.groupValues[4], m.value
            )
        }
        timeWithMeridiem.find(text)?.let { m ->
            val hour = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            return timeFrom(hour, minute, m.groupValues[3], "", m.value)
        }
        timeWithQualifier.find(text)?.let { m ->
            val hour = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            return timeFrom(hour, minute, "", m.groupValues[3], m.value)
        }
        wordTime.find(text)?.let { m ->
            val word = m.groupValues[1].lowercase(Locale.ENGLISH)
            val hour = hourWords[word] ?: return@let
            val meridiem = when (word) {
                "noon" -> "pm"
                "midnight" -> "am"
                else -> m.groupValues[2]
            }
            return timeFrom(hour, 0, meridiem, m.groupValues[3], m.value)
        }
        if (isTonight) return ExtractedTime(LocalTime.of(20, 0), "tonight")
        return null
    }

    private fun meridiemFrom(qualifier: String): String = when (qualifier.lowercase(Locale.ENGLISH)) {
        "morning" -> "am"
        "afternoon", "evening", "night" -> "pm"
        else -> ""
    }

    /** A 1-12 hour with no am/pm or qualifier is ambiguous and is flagged, not guessed. */
    private fun timeFrom(
        hour: Int,
        minute: Int,
        explicitMeridiem: String,
        qualifier: String,
        match: String
    ): ExtractedTime? {
        if (hour !in 0..23 || minute !in 0..59) return null
        val meridiem = explicitMeridiem.lowercase(Locale.ENGLISH).ifBlank { meridiemFrom(qualifier) }
        val value = when (meridiem) {
            "am" -> LocalTime.of(hour % 12, minute)
            "pm" -> LocalTime.of(hour % 12 + 12, minute)
            else -> if (hour <= 12) LocalTime.of(hour % 12, minute) else LocalTime.of(hour, minute)
        }
        return ExtractedTime(value, match, ambiguous = meridiem.isBlank() && hour in 1..12)
    }

    private fun daysIn(phrase: String): Set<DayOfWeek> {
        val lower = phrase.lowercase(Locale.ENGLISH)
        return weekdayNames.filterKeys { it in lower }.values.toSet()
    }
}
