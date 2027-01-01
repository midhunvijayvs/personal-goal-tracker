package com.soulcast.personalassistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Turns the stored events into alarms and sets them with AlarmManager.setAlarmClock,
 * which Android never delays (not even in battery saver / Doze).
 */
object AlarmScheduler {
    private const val BASE_CODE = 1000
    private const val MAX_ALARMS = 60
    const val ALL_DAY_HOUR = 9

    const val EXTRA_KEY = "key"
    const val EXTRA_TITLE = "title"
    const val EXTRA_START = "start"
    const val EXTRA_ALL_DAY = "allDay"
    const val EXTRA_TRIGGER = "trigger"
    const val EXTRA_END = "end"
    const val EXTRA_EMAIL = "email"
    const val EXTRA_CALENDAR = "calendar"
    const val EXTRA_LOCATION = "location"
    const val EXTRA_COLOR = "color"

    data class Alarm(val key: String, val title: String, val start: Long, val allDay: Boolean, val trigger: Long,
                     val end: Long = start, val email: String = "", val calendar: String = "", val location: String = "",
                     val color: String = "")

    fun computeAlarms(ctx: Context): List<Alarm> {
        val now = System.currentTimeMillis()
        val cfg = Prefs.obj(ctx, Prefs.KEY_CONFIG)
        val reminderMin = cfg.optInt("reminderMinutes", 15)
        val off = cfg.optJSONObject("alarmOff") ?: JSONObject()
        val events = Prefs.obj(ctx, Prefs.KEY_EVENTS)
        val out = ArrayList<Alarm>()
        for (email in Prefs.accounts(ctx)) {
            val list = events.optJSONArray(email) ?: continue
            for (i in 0 until list.length()) {
                val e = list.getJSONObject(i)
                val key = e.optString("key")
                val series = e.optString("seriesKey", "")
                if (off.optBoolean(key) || (series.isNotEmpty() && off.optBoolean(series))) continue
                val start = e.optLong("start")
                val allDay = e.optBoolean("allDay")
                // The event's own Google Calendar notifications (e.g. "2 days before"); when it has
                // none, the default from Settings (all-day events: 9:00 AM that day).
                val own = e.optJSONArray("reminders")
                val triggers = ArrayList<Long>()
                if (own != null && own.length() > 0) {
                    for (k in 0 until own.length()) triggers.add(start - own.optLong(k) * 60_000L)
                } else if (allDay) {
                    triggers.add(Calendar.getInstance().apply {
                        timeInMillis = start
                        set(Calendar.HOUR_OF_DAY, ALL_DAY_HOUR); set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis)
                } else triggers.add(start - reminderMin * 60_000L)
                for (trigger in triggers.distinct()) {
                    if (trigger > now) out.add(Alarm(key, e.optString("title"), start, allDay, trigger,
                        e.optLong("end", start), e.optString("email", email), e.optString("calendar"), e.optString("location"),
                        e.optString("color")))
                }
            }
        }
        // Snoozes and test alarms
        val oneOffs = Prefs.arr(ctx, Prefs.KEY_ONE_OFFS)
        val keep = JSONArray()
        for (i in 0 until oneOffs.length()) {
            val o = oneOffs.getJSONObject(i)
            val trigger = o.optLong("trigger")
            if (trigger > now) {
                keep.put(o)
                out.add(Alarm(o.optString("key"), o.optString("title"), o.optLong("start"), o.optBoolean("allDay"), trigger,
                    o.optLong("end", o.optLong("start")), o.optString("email"), o.optString("calendar"), o.optString("location"),
                    o.optString("color")))
            }
        }
        Prefs.put(ctx, Prefs.KEY_ONE_OFFS, keep.toString())
        out.sortBy { it.trigger }
        return out
    }

    @Synchronized
    fun rescheduleAll(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = Prefs.get(ctx)
        val oldCount = prefs.getInt(Prefs.KEY_SCHEDULED_COUNT, 0)
        for (i in 0 until oldCount) {
            val pi = PendingIntent.getBroadcast(ctx, BASE_CODE + i, Intent(ctx, AlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) { am.cancel(pi); pi.cancel() }
        }
        val alarms = computeAlarms(ctx).take(MAX_ALARMS)
        val showIntent = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val saved = JSONArray()
        alarms.forEachIndexed { i, a ->
            val intent = Intent(ctx, AlarmReceiver::class.java)
                .putExtra(EXTRA_KEY, a.key).putExtra(EXTRA_TITLE, a.title)
                .putExtra(EXTRA_START, a.start).putExtra(EXTRA_ALL_DAY, a.allDay)
                .putExtra(EXTRA_TRIGGER, a.trigger)
                .putExtra(EXTRA_END, a.end).putExtra(EXTRA_EMAIL, a.email)
                .putExtra(EXTRA_CALENDAR, a.calendar).putExtra(EXTRA_LOCATION, a.location)
                .putExtra(EXTRA_COLOR, a.color)
            val pi = PendingIntent.getBroadcast(ctx, BASE_CODE + i, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(a.trigger, showIntent), pi)
            } catch (e: SecurityException) {
                // Exact alarms not allowed (the permissions screen shows this); best effort instead.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a.trigger, pi)
            }
            saved.put(JSONObject().put("title", a.title).put("at", a.trigger))
        }
        prefs.edit()
            .putInt(Prefs.KEY_SCHEDULED_COUNT, alarms.size)
            .putString(Prefs.KEY_SCHEDULED, saved.toString())
            .apply()
    }

    /** Adds a one-off alarm (snooze or test) and re-sets everything. */
    fun addOneOff(ctx: Context, key: String, title: String, start: Long, allDay: Boolean, trigger: Long,
                  end: Long = start, email: String = "", calendar: String = "", location: String = "", color: String = "") {
        val list = Prefs.arr(ctx, Prefs.KEY_ONE_OFFS)
        list.put(JSONObject().put("key", key).put("title", title).put("start", start)
            .put("allDay", allDay).put("trigger", trigger).put("end", end).put("email", email)
            .put("calendar", calendar).put("location", location).put("color", color))
        Prefs.put(ctx, Prefs.KEY_ONE_OFFS, list.toString())
        rescheduleAll(ctx)
    }

    fun canScheduleExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }
}
