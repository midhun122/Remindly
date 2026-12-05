package com.midhun.remindly.voice

import android.content.Context

/** Recognition locale for dictation. Indian English is the default for Remindly's audience. */
object SpeechLanguage {
    val options = listOf(
        "en-IN" to "Indian English",
        "en-US" to "US English",
        "en-GB" to "UK English"
    )

    fun current(context: Context): String {
        val saved = prefs(context).getString(KEY, "en-IN") ?: "en-IN"
        return options.firstOrNull { it.first == saved }?.first ?: "en-IN"
    }

    fun label(tag: String): String = options.firstOrNull { it.first == tag }?.second ?: "Indian English"

    fun save(context: Context, tag: String) {
        prefs(context).edit().putString(KEY, tag).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "remindly_speech"
    private const val KEY = "language"
}
