package com.midhun.remindly.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Handles the Done, Snooze and silence-expiry actions for reminders. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val spec = intent.toAlarmSpec() ?: return

        when (intent.action) {
            ACTION_DONE -> {
                AlarmNotifications.cancel(context, spec)
                // goAsync keeps this receiver alive until the saved list has been updated.
                val pending = goAsync()
                ReminderActions.markDone(context, spec.id) { pending.finish() }
            }

            ACTION_SNOOZE -> {
                AlarmNotifications.cancel(context, spec)
                val pending = goAsync()
                ReminderActions.snooze(context, spec, SNOOZE_MINUTES) { pending.finish() }
            }

            ACTION_SILENCE_EXPIRED -> {
                // The silent placeholder becomes the Missed notification, or goes away if the
                // reminder was completed or rescheduled during the grace period.
                val pending = goAsync()
                ReminderActions.finishSilence(context, spec) { pending.finish() }
            }

            else -> Unit
        }
    }

    companion object {
        private const val ACTION_DONE = "com.midhun.remindly.action.NOTIFICATION_DONE"
        private const val ACTION_SNOOZE = "com.midhun.remindly.action.NOTIFICATION_SNOOZE"
        private const val ACTION_SILENCE_EXPIRED = "com.midhun.remindly.action.SILENCE_EXPIRED"
        const val SNOOZE_MINUTES = 10

        fun doneIntent(context: Context, spec: AlarmSpec): Intent = spec.putInto(
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ACTION_DONE)
                .setData(Uri.parse("remindly://action/done/${spec.id}"))
        )

        fun snoozeIntent(context: Context, spec: AlarmSpec): Intent = spec.putInto(
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ACTION_SNOOZE)
                .setData(Uri.parse("remindly://action/snooze/${spec.id}"))
        )

        /** Fires when the silent grace period after Silence ends. */
        fun silenceExpiredIntent(context: Context, spec: AlarmSpec): Intent = spec.putInto(
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ACTION_SILENCE_EXPIRED)
                .setData(Uri.parse("remindly://silence/${spec.id}"))
        )
    }
}
