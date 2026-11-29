package com.midhun.remindly.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.midhun.remindly.R

/**
 * Plays the alarm. It runs as a foreground service (type: media playback) so Android keeps it
 * alive and allows sound while the app is in the background, plays on the ALARM audio stream,
 * vibrates, and stops by itself after 60 seconds.
 */
class AlarmService : Service() {

    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var current: AlarmSpec? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { onTimeout() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The notification buttons carry their own spec, so Done and Snooze still work when
        // Android has killed the process and this is a brand new service. Fall back to the alarm
        // ringing in memory for any intent that has no extras.
        val actionSpec = intent?.toAlarmSpec() ?: current

        when (intent?.action) {
            ACTION_START -> {
                val spec = intent.toAlarmSpec()
                if (spec != null) {
                    startRinging(spec)
                } else {
                    stopSelf()
                }
            }

            ACTION_DONE -> if (actionSpec != null) done(actionSpec) else stopRinging()
            ACTION_SILENCE, LEGACY_ACTION_DISMISS ->
                if (actionSpec != null) silence(actionSpec) else stopRinging()
            ACTION_SNOOZE -> {
                val minutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
                if (actionSpec != null) snooze(actionSpec, minutes) else stopRinging()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRinging(spec: AlarmSpec) {
        stopPlayback()
        current = spec

        // The alarm screen watches this, so set it before the notification launches that screen.
        AlarmState.set(spec)

        try {
            val notification = AlarmNotifications.ringing(this, spec)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    AlarmNotifications.RINGING_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(AlarmNotifications.RINGING_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not start as a foreground service", e)
            AlarmState.set(null)
            AlarmNotifications.postMissed(this, spec)
            stopSelf()
            return
        }

        acquireWakeLock()
        try {
            startSound()
        } finally {
            // Vibration does not depend on the audio source: even a device with a broken ringtone
            // provider must keep alerting if sound setup fails.
            startVibration()
        }

        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, RING_DURATION_MILLIS)
    }

    /** The task is finished: mark the reminder done, then stop ringing. */
    private fun done(spec: AlarmSpec) {
        ReminderActions.markDone(this, spec.id)
        stopRinging()
    }

    /**
     * Silence: stop the sound and vibration at once, but keep a silent notification for the grace
     * period. The reminder stays pending and is hidden from Missed until the grace ends; then it
     * becomes Missed unless it was completed or rescheduled in the meantime.
     */
    private fun silence(spec: AlarmSpec) {
        stopPlayback()
        AlarmState.set(null)

        val until = System.currentTimeMillis() + SILENCE_GRACE_MILLIS

        // Set the expiry alarm first and persist the window before changing what the user sees.
        // If Android kills the process in between, the alarm still runs and the reminder still
        // knows it is inside the grace period.
        AlarmScheduler.scheduleSilenceExpiry(this, spec, until)
        ReminderActions.silence(this, spec, until) { applied ->
            // The placeholder is posted unconditionally. Even when the alarm has no entry in the
            // reminder list (the test alarm), the notification must stay visible and silent for the
            // whole grace period; the expiry alarm is the single place that decides whether it
            // becomes Missed or is simply removed.
            if (!applied) Log.w(TAG, "Silenced alarm has no pending reminder: ${spec.id}")
            // Post before dropping the foreground notification, so the user never sees the alarm
            // vanish and come back.
            AlarmNotifications.showSilenced(this, spec)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Stop the noise and the notification when there is no reminder to hand over to Missed. */
    private fun stopRinging() {
        stopPlayback()
        AlarmState.set(null)
        NotificationManagerCompat.from(this).cancel(AlarmNotifications.RINGING_NOTIFICATION_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun snooze(spec: AlarmSpec, minutes: Int) {
        ReminderActions.snooze(this, spec, minutes)
        stopRinging()
    }

    /** Nobody answered within 60 seconds: stop the noise, but leave a notification behind. */
    private fun onTimeout() {
        val spec = current
        stopPlayback()
        AlarmState.set(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (spec != null) AlarmNotifications.postMissed(this, spec)
        stopSelf()
    }

    /**
     * Plays the alarm on the ALARM stream. The sound is produced here, never by the notification
     * channel (which is deliberately silent).
     *
     * A custom tone chosen in Settings wins; otherwise the phone's own default alarm sound is used.
     * System tones can still fail on some devices (an OEM "None" mapping, a provider that cannot
     * open the URI, a ringtone that decodes silently), so MediaPlayer and the framework Ringtone
     * player are both tried, followed by the notification tones and finally the WAV shipped with
     * the app. That last resort is what keeps a broken system tone from leaving the phone vibrating
     * with no sound.
     */
    private fun startSound() {
        logVolume()

        for (uri in soundCandidates()) {
            if (playWithMediaPlayer(uri)) {
                Log.i(TAG, "Alarm sound: MediaPlayer playing $uri")
                return
            }
            if (playWithRingtone(uri)) {
                Log.i(TAG, "Alarm sound: Ringtone playing $uri")
                return
            }
        }
        if (playBundledSound()) {
            Log.i(TAG, "Alarm sound: bundled alarm playing")
            return
        }
        Log.e(TAG, "Alarm sound: nothing playable on this device, ringing with vibration only")
    }

    /**
     * Opens the bundled alarm straight from our own resources: no ringtone provider, content URI
     * or user-selected "None" tone is involved, so this source is the same on every device.
     */
    private fun playBundledSound(): Boolean {
        val mediaPlayer = MediaPlayer()
        return try {
            resources.openRawResourceFd(R.raw.alarm_fallback).use { fd ->
                mediaPlayer.setAudioAttributes(alarmAttributes())
                // MediaPlayer keeps its own copy of the descriptor, so closing this one is safe.
                mediaPlayer.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            mediaPlayer.isLooping = true
            mediaPlayer.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Bundled alarm player error $what/$extra")
                releasePlayer(mediaPlayer)
                true
            }
            mediaPlayer.prepare()
            mediaPlayer.start()
            player = mediaPlayer
            true
        } catch (e: Exception) {
            Log.w(TAG, "Bundled alarm sound could not be played", e)
            mediaPlayer.release()
            false
        }
    }

    /** Releases a player that failed, without touching whichever player is still current. */
    private fun releasePlayer(mediaPlayer: MediaPlayer) {
        if (player === mediaPlayer) player = null
        try {
            mediaPlayer.stop()
        } catch (e: IllegalStateException) {
            // Not started yet; nothing to stop.
        }
        mediaPlayer.release()
    }

    private fun soundCandidates(): List<Uri> {
        val candidates = mutableListOf<Uri>()
        // A tone picked in Settings takes precedence over whatever the phone currently uses.
        AlarmSound.customUri(this)?.let(candidates::add)
        RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?.let(candidates::add)
        candidates += RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_NOTIFICATION)
            ?.let(candidates::add)
        candidates += RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        return candidates.distinct()
    }

    private fun playWithMediaPlayer(uri: Uri): Boolean {
        val mediaPlayer = MediaPlayer()
        return try {
            mediaPlayer.setAudioAttributes(alarmAttributes())
            mediaPlayer.setDataSource(this, uri)
            mediaPlayer.isLooping = true
            // prepare()/start() returning is not proof of audible output: some OEM sources fail
            // asynchronously. Fall back to the bundled alarm if that happens mid-ring.
            mediaPlayer.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "MediaPlayer error $what/$extra for $uri, using bundled alarm")
                releasePlayer(mediaPlayer)
                playBundledSound()
                true
            }
            mediaPlayer.prepare()
            mediaPlayer.start()
            player = mediaPlayer
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer could not play $uri", e)
            mediaPlayer.release()
            false
        }
    }

    private fun playWithRingtone(uri: Uri): Boolean {
        val tone = try {
            RingtoneManager.getRingtone(this, uri)
        } catch (e: Exception) {
            Log.w(TAG, "No ringtone for $uri", e)
            null
        } ?: return false

        return try {
            tone.audioAttributes = alarmAttributes()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                tone.isLooping = true
            }
            tone.play()
            ringtone = tone
            true
        } catch (e: Exception) {
            Log.w(TAG, "Ringtone could not play $uri", e)
            false
        }
    }

    private fun alarmAttributes(): AudioAttributes = AudioAttributes.Builder()
        // USAGE_ALARM matters: it follows the alarm volume, and Android 17 allows it from the
        // background when the app holds the exact-alarm permission.
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Logged so a device test can tell a muted stream from a playback failure. */
    private fun logVolume() {
        val audio = getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        Log.i(
            TAG,
            "Alarm volume ${audio.getStreamVolume(AudioManager.STREAM_ALARM)}/$max, " +
                "ringer mode ${audio.ringerMode}"
        )
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = vib
        vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0), alarmAttributes())
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Remindly:alarm").apply {
            acquire(RING_DURATION_MILLIS + 10_000L)
        }
    }

    private fun stopPlayback() {
        handler.removeCallbacks(autoStop)
        player?.let {
            try {
                it.stop()
            } catch (e: IllegalStateException) {
                // Already stopped; nothing to do.
            }
            it.release()
        }
        player = null
        ringtone?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // Already stopped or the player died; nothing to do.
            }
        }
        ringtone = null
        vibrator?.cancel()
        vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopPlayback()
        AlarmState.set(null)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AlarmService"
        const val RING_DURATION_MILLIS = 60_000L
        const val DEFAULT_SNOOZE_MINUTES = 10

        /** How long a silenced alarm stays visible, and out of Missed, before it becomes Missed. */
        const val SILENCE_GRACE_MILLIS = 60_000L

        private const val ACTION_START = "com.midhun.remindly.action.START_RINGING"
        private const val ACTION_SILENCE = "com.midhun.remindly.action.SILENCE"
        // Old builds used this action for Silence; keep handling it so a notification posted
        // before an update still silences instead of falling through to stopSelf().
        private const val LEGACY_ACTION_DISMISS = "com.midhun.remindly.action.DISMISS"
        private const val ACTION_DONE = "com.midhun.remindly.action.DONE"
        private const val ACTION_SNOOZE = "com.midhun.remindly.action.SNOOZE"
        private const val EXTRA_SNOOZE_MINUTES = "com.midhun.remindly.extra.SNOOZE_MINUTES"

        fun startIntent(context: Context, spec: AlarmSpec): Intent =
            spec.putInto(Intent(context, AlarmService::class.java).setAction(ACTION_START))

        /** Stop the sound now and keep a silent notification for the grace period. */
        fun silenceIntent(context: Context, spec: AlarmSpec): Intent =
            spec.putInto(Intent(context, AlarmService::class.java).setAction(ACTION_SILENCE))

        /** Mark the reminder done and stop the alarm. */
        fun doneIntent(context: Context, spec: AlarmSpec): Intent =
            spec.putInto(Intent(context, AlarmService::class.java).setAction(ACTION_DONE))

        fun snoozeIntent(context: Context, spec: AlarmSpec, minutes: Int): Intent =
            spec.putInto(
                Intent(context, AlarmService::class.java)
                    .setAction(ACTION_SNOOZE)
                    .putExtra(EXTRA_SNOOZE_MINUTES, minutes)
            )
    }
}
