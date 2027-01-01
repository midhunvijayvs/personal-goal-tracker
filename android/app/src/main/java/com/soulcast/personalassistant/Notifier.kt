package com.soulcast.personalassistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifier {
    const val CHANNEL_ALARM = "event_alarms"
    const val CHANNEL_INFO = "app_info"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarm = NotificationChannel(CHANNEL_ALARM, "Event alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Full-screen alarms for calendar events"
            setSound(null, null)          // the alarm service plays its own looping sound
            enableVibration(false)        // and vibrates itself
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        val info = NotificationChannel(CHANNEL_INFO, "App messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Missed alarms and sign-in reminders"
        }
        nm.createNotificationChannel(alarm)
        nm.createNotificationChannel(info)
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 1,
        Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun post(ctx: Context, id: Int, title: String, text: String) {
        createChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL_INFO)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (e: SecurityException) { }
    }

    fun missed(ctx: Context, title: String, whenText: String) =
        post(ctx, ("missed" + title + whenText).hashCode(), "Missed alarm: $title", whenText)

    fun needsSignIn(ctx: Context, email: String) {
        // At most once every 12 hours per account.
        val p = Prefs.get(ctx)
        val k = "signin_notified_$email"
        val now = System.currentTimeMillis()
        if (now - p.getLong(k, 0) < 12 * 3_600_000L) return
        p.edit().putLong(k, now).apply()
        post(ctx, ("signin$email").hashCode(), "Calendar alarms paused for $email",
            "Google needs you to sign in again. Open Personal Assistant > Calendar and tap Sign in.")
    }
}
