package com.midhun.remindly.alarm

import android.content.Context
import android.net.Uri

/**
 * The alarm tone chosen in Settings. Null means "use the phone's default alarm sound"; a non-null
 * URI is one returned by the system ringtone picker (usually a content:// media-store URI).
 *
 * Kept in SharedPreferences like [AlarmStorage] so the service can read it synchronously while it
 * is starting playback: a DataStore flow would need a coroutine and could delay the alarm.
 */
object AlarmSound {
    private const val PREFS = "remindly_alarm_sound"
    private const val KEY_URI = "custom_uri"

    @JvmStatic
    fun customUri(context: Context): Uri? =
        prefs(context).getString(KEY_URI, null)?.let(Uri::parse)

    fun save(context: Context, uri: Uri?) {
        prefs(context).edit().apply {
            if (uri == null) remove(KEY_URI) else putString(KEY_URI, uri.toString())
            apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
