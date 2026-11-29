package com.midhun.remindly.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DayOfWeek

/**
 * Converts the reminder list to and from the JSON stored by [RemindlyStore].
 * Kept free of Android types so the format can be tested without a device.
 */
internal object ReminderJson {

    fun decode(raw: String?): List<Reminder> {
        if (raw == null) return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                Reminder(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    triggerAtMillis = o.getLong("at"),
                    completed = o.optBoolean("done", false),
                    mode = ReminderMode.entries.firstOrNull { it.name == o.optString("mode") }
                        ?: ReminderMode.ALARM,
                    silencedUntilMillis = if (o.has("silencedUntil") && !o.isNull("silencedUntil")) {
                        o.getLong("silencedUntil")
                    } else {
                        null
                    },
                    recurrence = decodeRecurrence(o)
                )
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    fun encode(list: List<Reminder>): String {
        val array = JSONArray()
        list.forEach { r ->
            val o = JSONObject()
                .put("id", r.id)
                .put("title", r.title)
                .put("at", r.triggerAtMillis)
                .put("done", r.completed)
                .put("mode", r.mode.name)
            r.silencedUntilMillis?.let { o.put("silencedUntil", it) }
            // Non-recurring reminders keep the exact old JSON shape: no "recurrence" key.
            encodeRecurrence(r.recurrence)?.let { o.put("recurrence", it) }
            array.put(o)
        }
        return array.toString()
    }

    /** Missing, unknown or malformed recurrence data means a one-time reminder. */
    private fun decodeRecurrence(o: JSONObject): Recurrence {
        val saved = o.optJSONObject("recurrence") ?: return Recurrence.None
        return when (saved.optString("type")) {
            "DAILY" -> Recurrence.Daily
            "WEEKLY" -> {
                val days = saved.optJSONArray("days")
                val selected = mutableSetOf<DayOfWeek>()
                if (days != null) {
                    for (i in 0 until days.length()) {
                        val name = days.optString(i)
                        DayOfWeek.entries.firstOrNull { it.name == name }?.let(selected::add)
                    }
                }
                Recurrence.Weekly(selected)
            }
            "MONTHLY" -> {
                val day = saved.optInt("day", 0)
                if (day in 1..31) Recurrence.Monthly(day) else Recurrence.None
            }
            else -> Recurrence.None
        }
    }

    /** Null for [Recurrence.None], so old data and one-time reminders stay unchanged. */
    private fun encodeRecurrence(recurrence: Recurrence): JSONObject? = when (recurrence) {
        Recurrence.None -> null
        Recurrence.Daily -> JSONObject().put("type", "DAILY")
        is Recurrence.Weekly -> JSONObject()
            .put("type", "WEEKLY")
            .put("days", JSONArray(recurrence.daysOfWeek.sortedBy { it.ordinal }.map { it.name }))
        is Recurrence.Monthly -> JSONObject()
            .put("type", "MONTHLY")
            .put("day", recurrence.dayOfMonth)
    }
}
