package com.midhun.remindly.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.remindlyDataStore by preferencesDataStore(name = "remindly")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** What a save changed: the list before and after. */
data class ReminderChange(val before: List<Reminder>, val after: List<Reminder>)

/**
 * Saves the theme choice and the reminders on the phone.
 * Reminders are stored as JSON for now; this is replaced by a Room database in the next phase.
 */
class RemindlyStore(context: Context) {

    private val dataStore = context.applicationContext.remindlyDataStore

    val themeMode: Flow<ThemeMode> = dataStore.data
        .map { prefs ->
            val saved = prefs[THEME_KEY]
            ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM
        }
        .distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_KEY] = mode.name }
    }

    val reminders: Flow<List<Reminder>> = dataStore.data
        .map { prefs -> ReminderJson.decode(prefs[REMINDERS_KEY]) }
        .distinctUntilChanged()

    /**
     * Reads the current list, applies [transform], and saves the result in one atomic step.
     * Returns the list before and after, so alarms can be scheduled or cancelled to match.
     */
    suspend fun updateReminders(transform: (List<Reminder>) -> List<Reminder>): ReminderChange {
        var before: List<Reminder> = emptyList()
        var after: List<Reminder> = emptyList()
        dataStore.edit { prefs ->
            before = ReminderJson.decode(prefs[REMINDERS_KEY])
            after = transform(before)
            prefs[REMINDERS_KEY] = ReminderJson.encode(after)
        }
        return ReminderChange(before, after)
    }

    private companion object {
        val THEME_KEY = stringPreferencesKey("theme_mode")
        val REMINDERS_KEY = stringPreferencesKey("reminders_json")
    }
}
