package com.soulcast.personalassistant

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import java.text.DateFormat
import java.util.Date

/**
 * Rings an alarm like the Clock app: looping alarm sound on the alarm volume, vibration,
 * and a full-screen screen over the lock screen, until Dismiss or Snooze.
 * Stops by itself after 10 minutes (like the Clock app) and leaves a "Missed alarm" notification.
 */
class AlarmService : Service() {
    companion object {
        const val ACTION_RING = "com.soulcast.personalassistant.RING"
        const val ACTION_DISMISS = "com.soulcast.personalassistant.DISMISS"
        const val ACTION_SNOOZE = "com.soulcast.personalassistant.SNOOZE"
        private const val NOTIF_ID = 4201
        private const val AUTO_STOP_MS = 10 * 60 * 1000L

        /** The alarm now ringing, or null. Read by AlarmActivity. */
        @Volatile var current: Bundle? = null
        /** AlarmActivity listens so it can update or close itself. */
        @Volatile var listener: (() -> Unit)? = null

        fun whenText(ctx: Context, b: Bundle): String {
            val start = b.getLong(AlarmScheduler.EXTRA_START)
            val now = System.currentTimeMillis()
            val mins = Math.round((start - now) / 60_000.0)
            if (b.getBoolean(AlarmScheduler.EXTRA_ALL_DAY)) {
                return if (start <= now) "All day today" else "All day, " + relative(mins)
            }
            val t = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(start))
            val day = if (android.text.format.DateUtils.isToday(start)) "" else
                android.text.format.DateUtils.formatDateTime(ctx, start,
                    android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY) + " "
            return when {
                mins > 1 -> "Starts $day$t (${relative(mins)})"
                mins >= -1 -> "Starts now ($t)"
                else -> "Started at $t"
            }
        }

        /** "in 15 minutes", "in 3 h 20 min", "in 2 days". */
        fun relative(mins: Long): String = when {
            mins < 60 -> "in $mins minute" + (if (mins == 1L) "" else "s")
            mins < 48 * 60 -> "in ${mins / 60} h" + (if (mins % 60 != 0L) " ${mins % 60} min" else "")
            else -> "in ${Math.round(mins / 1440.0)} days"
        }
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable {
        current?.let { Notifier.missed(this, it.getString(AlarmScheduler.EXTRA_TITLE) ?: "Event", whenText(this, it)) }
        stopAlarm()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> ring(intent.extras ?: Bundle())
            ACTION_SNOOZE -> {
                current?.let { b ->
                    val mins = Prefs.obj(this, Prefs.KEY_CONFIG).optInt("snoozeMinutes", 5).coerceAtLeast(1)
                    val key = b.getString(AlarmScheduler.EXTRA_KEY) ?: "snooze"
                    AlarmScheduler.addOneOff(this, if (key.startsWith("snooze|")) key else "snooze|$key",
                        b.getString(AlarmScheduler.EXTRA_TITLE) ?: "Event",
                        b.getLong(AlarmScheduler.EXTRA_START), b.getBoolean(AlarmScheduler.EXTRA_ALL_DAY),
                        System.currentTimeMillis() + mins * 60_000L,
                        b.getLong(AlarmScheduler.EXTRA_END, b.getLong(AlarmScheduler.EXTRA_START)),
                        b.getString(AlarmScheduler.EXTRA_EMAIL) ?: "", b.getString(AlarmScheduler.EXTRA_CALENDAR) ?: "",
                        b.getString(AlarmScheduler.EXTRA_LOCATION) ?: "", b.getString(AlarmScheduler.EXTRA_COLOR) ?: "")
                }
                stopAlarm()
            }
            else -> stopAlarm()   // ACTION_DISMISS, or restarted with no intent
        }
        return START_NOT_STICKY
    }

    private fun ring(b: Bundle) {
        Notifier.createChannels(this)
        // A second alarm while one is ringing: the first one is kept as a missed notification.
        current?.let { Notifier.missed(this, it.getString(AlarmScheduler.EXTRA_TITLE) ?: "Event", whenText(this, it)) }
        current = b

        val notification = buildNotification(b)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PersonalAssistant:alarm").apply {
                acquire(AUTO_STOP_MS + 60_000L)
            }
        }
        startSound()
        startVibration()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)

        // Opens the alarm screen directly when allowed (the full-screen intent covers the lock screen case).
        try {
            startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
        listener?.invoke()
    }

    private fun buildNotification(b: Bundle): android.app.Notification {
        val title = b.getString(AlarmScheduler.EXTRA_TITLE) ?: "Event"
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val screen = PendingIntent.getActivity(this, 10,
            Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), flags)
        val dismiss = PendingIntent.getService(this, 11, Intent(this, AlarmService::class.java).setAction(ACTION_DISMISS), flags)
        val snooze = PendingIntent.getService(this, 12, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE), flags)
        return NotificationCompat.Builder(this, Notifier.CHANNEL_ALARM)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(whenText(this, b))
            .setSubText(b.getString(AlarmScheduler.EXTRA_EMAIL)?.takeIf { it.isNotBlank() })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(0, "Snooze", snooze)
            .addAction(0, "Dismiss", dismiss)
            .build()
    }

    private fun startSound() {
        if (player != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val uris = listOfNotNull(
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        )
        for (uri in uris) {
            try {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                mp.start()
                player = mp
                return
            } catch (e: Exception) { }
        }
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = v
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 700), 0), attrs)
    }

    private fun stopAlarm() {
        handler.removeCallbacks(autoStop)
        try { player?.stop() } catch (e: Exception) { }
        player?.release(); player = null
        vibrator?.cancel(); vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        current = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        listener?.invoke()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        try { player?.stop() } catch (e: Exception) { }
        player?.release(); player = null
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
