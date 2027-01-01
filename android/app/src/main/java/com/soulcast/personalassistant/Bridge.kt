package com.soulcast.personalassistant

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** window.AndroidBridge in the page. Every method refuses to work unless our own site is loaded. */
class Bridge(private val act: MainActivity) {
    private val ctx: Context get() = act.applicationContext

    @JavascriptInterface fun isNative(): Boolean = act.pageIsOurs

    @JavascriptInterface fun authorize(id: String, scope: String, hint: String) {
        if (!act.pageIsOurs) return
        act.requestAuth(id, scope, hint)
    }

    /** Accounts, reminder minutes, snooze and per-event switches from the page. */
    @JavascriptInterface fun setAlarmConfig(json: String) {
        if (!act.pageIsOurs) return
        val newCfg = try { JSONObject(json) } catch (e: Exception) { return }
        val oldAccounts = Prefs.accounts(ctx)
        Prefs.put(ctx, Prefs.KEY_CONFIG, newCfg.toString())
        if (Prefs.accounts(ctx) != oldAccounts) SyncWorker.syncNow(ctx)
        else Thread { AlarmScheduler.rescheduleAll(ctx) }.start()
    }

    @JavascriptInterface fun syncNow() {
        if (!act.pageIsOurs) return
        SyncWorker.syncNow(ctx)
    }

    @JavascriptInterface fun testAlarm(seconds: Int) {
        if (!act.pageIsOurs) return
        val at = System.currentTimeMillis() + seconds.coerceIn(3, 600) * 1000L
        val email = Prefs.accounts(ctx).firstOrNull() ?: ""
        Thread {
            AlarmScheduler.addOneOff(ctx, "test|$at", "Test alarm", at + 15 * 60_000L, false, at,
                at + 75 * 60_000L, email, "", "This is how your event alarms will look")
        }.start()
    }

    @JavascriptInterface fun print() {
        if (!act.pageIsOurs) return
        act.printPage()
    }

    @JavascriptInterface fun openExternal(url: String) {
        if (!act.pageIsOurs || !url.startsWith("https://")) return
        act.runOnUiThread { try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { } }
    }

    @JavascriptInterface fun permissionStatus(): String {
        if (!act.pageIsOurs) return "{}"
        val items = JSONArray()
        fun item(key: String, label: String, ok: Boolean, detail: String = "", always: Boolean = false) =
            items.put(JSONObject().put("key", key).put("label", label).put("ok", ok).put("detail", detail).put("always", always))

        val notifOk = NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        item("notifications", "Notifications allowed", notifOk, "Needed to show the alarm.")

        item("exact", "Alarms at the exact time", AlarmScheduler.canScheduleExact(ctx), "Android setting \"Alarms & reminders\".")

        val fullOk = if (Build.VERSION.SDK_INT >= 34) {
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent()
        } else true
        item("fullscreen", "Full-screen alarm over the lock screen", fullOk)

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        item("battery", "No battery restriction", pm.isIgnoringBatteryOptimizations(ctx.packageName),
            "Lets the app check your calendars with the app closed.")

        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val vol = am.getStreamVolume(AudioManager.STREAM_ALARM)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        item("volume", "Alarm volume", vol > 0, "Now ${vol * 100 / max}%. The alarm rings at your phone's alarm volume.", true)

        item("autostart", "Autostart / background activity", true,
            "On Xiaomi, Redmi, Oppo, Vivo, Realme and OnePlus: allow Autostart and set Battery to \"No restrictions\" on the app's page.", true)

        val p = Prefs.get(ctx)
        val last = p.getLong(Prefs.KEY_LAST_SYNC, 0)
        val errors = Prefs.obj(ctx, Prefs.KEY_SYNC_ERRORS)
        val errText = errors.keys().asSequence().joinToString("; ") { "$it: ${errors.optString(it)}" }
        val accounts = Prefs.accounts(ctx)
        val syncDetail = when {
            accounts.isEmpty() -> "No calendars connected."
            last == 0L -> "Not synced yet."
            else -> "Last checked " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last)) +
                (if (errText.isNotEmpty()) ". $errText" else "")
        }
        item("sync", "Calendar sync on this phone", accounts.isNotEmpty() && last > 0 && errText.isEmpty(), syncDetail, true)

        val next = JSONArray()
        val sched = Prefs.arr(ctx, Prefs.KEY_SCHEDULED)
        val now = System.currentTimeMillis()
        for (i in 0 until sched.length()) {
            val a = sched.getJSONObject(i)
            if (a.optLong("at") > now) next.put(a)
            if (next.length() >= 5) break
        }
        return JSONObject().put("items", items).put("nextAlarms", next).toString()
    }

    @JavascriptInterface fun openPermission(key: String) {
        if (!act.pageIsOurs) return
        act.runOnUiThread {
            val pkg = Uri.parse("package:" + ctx.packageName)
            val intent: Intent? = when (key) {
                "notifications" -> {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                        act.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                        act.notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS); null
                    } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                }
                "exact" -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else null
                "fullscreen" -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg) else null
                "battery" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                "volume" -> Intent(Settings.ACTION_SOUND_SETTINGS)
                "sync" -> { SyncWorker.syncNow(ctx); null }
                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            }
            if (intent != null) {
                try { act.startActivity(intent) }
                catch (e: Exception) {
                    try { act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) } catch (e2: Exception) { }
                }
            }
        }
    }
}
