package com.midhun.remindly.alarm

import android.content.Context
import com.midhun.remindly.data.RemindlyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the alarm screen and the notification buttons do to a reminder.
 * They work even when the app itself isn't open, and the app updates by itself if it is.
 */
object ReminderActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The task is finished: mark it completed and cancel anything still scheduled for it. */
    fun markDone(context: Context, id: String, onFinished: () -> Unit = {}) {
        val appContext = context.applicationContext
        AlarmScheduler.cancel(appContext, id)
        AlarmScheduler.cancelSilenceExpiry(appContext, id)
        // A silenced (or missed) notification for this reminder must go away as soon as it is done.
        AlarmNotifications.cancel(appContext, AlarmSpec(id, "", 0L))
        scope.launch {
            try {
                RemindlyStore(appContext).updateReminders { list ->
                    list.map {
                        if (it.id == id) {
                            it.copy(completed = true, silencedUntilMillis = null)
                        } else {
                            it
                        }
                    }
                }
            } finally {
                onFinished()
            }
        }
    }

    /** Ring again in [minutes]. The reminder stays pending, with its new time. */
    fun snooze(context: Context, spec: AlarmSpec, minutes: Int, onFinished: () -> Unit = {}) {
        val appContext = context.applicationContext
        val later = spec.copy(triggerAtMillis = System.currentTimeMillis() + minutes * 60_000L)
        AlarmScheduler.schedule(appContext, later)
        AlarmScheduler.cancelSilenceExpiry(appContext, spec.id)
        // Rescheduling ends any grace period, so its silent placeholder must not linger.
        AlarmNotifications.cancel(appContext, spec)
        scope.launch {
            try {
                RemindlyStore(appContext).updateReminders { list ->
                    list.map {
                        if (it.id == spec.id) {
                            it.copy(
                                triggerAtMillis = later.triggerAtMillis,
                                completed = false,
                                silencedUntilMillis = null
                            )
                        } else {
                            it
                        }
                    }
                }
            } finally {
                onFinished()
            }
        }
    }

    /**
     * Record the end of the silent grace period. The sound is already stopped; this keeps the
     * reminder out of Missed until [untilMillis] even if the expiry alarm is lost. [onFinished]
     * receives true when the window was actually stored, so the caller only shows the silent
     * placeholder for a reminder that is still pending.
     */
    fun silence(
        context: Context,
        spec: AlarmSpec,
        untilMillis: Long,
        onFinished: (Boolean) -> Unit = {}
    ) {
        val appContext = context.applicationContext
        var applied = false
        scope.launch {
            try {
                RemindlyStore(appContext).updateReminders { list ->
                    list.map {
                        if (it.id == spec.id && !it.completed) {
                            applied = true
                            it.copy(silencedUntilMillis = untilMillis)
                        } else {
                            it
                        }
                    }
                }
            } finally {
                onFinished(applied)
            }
        }
    }

    /**
     * End of the silent grace period: clear the window and turn the silent placeholder into a
     * Missed notification, unless the reminder was completed, deleted or rescheduled meanwhile.
     * Idempotent: a duplicate alarm only replaces the same Missed notification, and a reminder
     * that moved on is left alone.
     */
    fun finishSilence(context: Context, spec: AlarmSpec, onFinished: () -> Unit = {}) {
        val appContext = context.applicationContext
        AlarmScheduler.cancelSilenceExpiry(appContext, spec.id)
        scope.launch {
            try {
                val change = RemindlyStore(appContext).updateReminders { list ->
                    list.map {
                        if (it.id == spec.id) it.copy(silencedUntilMillis = null) else it
                    }
                }

                val reminder = change.after.firstOrNull { it.id == spec.id }
                val missed = reminder != null && !reminder.completed &&
                    reminder.triggerAtMillis <= System.currentTimeMillis()
                val stillSilenced = change.before
                    .firstOrNull { it.id == spec.id }
                    ?.silencedUntilMillis != null

                when {
                    // Only a grace period that was actually stored can end as Missed. This keeps a
                    // duplicate expiry (or a stale alarm) from creating a second Missed transition.
                    stillSilenced && missed -> AlarmNotifications.postMissed(appContext, spec)
                    // An active grace period that was completed, deleted or rescheduled: drop the
                    // placeholder. Deleted/already-finalised reminders need no notification change.
                    stillSilenced -> AlarmNotifications.cancel(appContext, spec)
                    else -> Unit
                }
            } finally {
                onFinished()
            }
        }
    }

    /**
     * Re-creates the silence expiry alarms after a reboot, app update, clock change or re-granted
     * exact-alarm permission. AlarmManager forgets all alarms in those cases, but the grace period
     * itself is in the saved reminder, so it can be restored. A window that ended while the phone
     * was off is finalised here instead of being left stuck in the list.
     */
    fun restoreSilenceExpiries(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val now = System.currentTimeMillis()
            RemindlyStore(appContext).reminders.first().forEach { reminder ->
                val until = reminder.silencedUntilMillis ?: return@forEach
                val spec = reminder.toAlarmSpec()
                if (!reminder.completed && until > now) {
                    AlarmScheduler.scheduleSilenceExpiry(appContext, spec, until)
                } else if (!reminder.completed) {
                    finishSilence(appContext, spec)
                }
            }
        }
    }
}
