package com.soulcast.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Reads the next 31 days of events (so reminders set days ahead still ring) from every connected Google account and stores them,
 * then re-sets the alarms. Read only: nothing is ever written to Google Calendar.
 * Uses the same rules as the web page: only calendars the account owns, only normal
 * events (no birthdays, Gmail events, working location, out of office, focus time),
 * no cancelled or declined events.
 */
object CalendarSync {
    private const val BASE = "https://www.googleapis.com/calendar/v3"
    private val SKIP_CALENDAR = Regex("#(holiday|contacts|weeknum)@")
    // Google Calendar's event colours (same list as the web page).
    private val EVENT_COLORS = mapOf("1" to "#7986CB", "2" to "#33B679", "3" to "#8E24AA", "4" to "#E67C73",
        "5" to "#F6BF26", "6" to "#F4511E", "7" to "#039BE5", "8" to "#616161", "9" to "#3F51B5",
        "10" to "#0B8043", "11" to "#D50000")

    class AuthException : IOException("Google sign-in expired")

    /** Blocking; run on a background thread. */
    @Synchronized
    fun syncAll(ctx: Context) {
        val accounts = Prefs.accounts(ctx)
        val oldCache = Prefs.obj(ctx, Prefs.KEY_EVENTS)
        val newCache = JSONObject()
        val errors = JSONObject()
        val now = System.currentTimeMillis()
        for (email in accounts) {
            try {
                newCache.put(email, fetchAccount(ctx, email, now - 3_600_000L, now + 31 * 86_400_000L))
            } catch (e: Exception) {
                // Keep the last good copy so existing alarms still ring when offline.
                if (oldCache.has(email)) newCache.put(email, oldCache.getJSONArray(email))
                val needsSignIn = e is AuthException || e is com.google.android.gms.auth.UserRecoverableAuthException ||
                    e is com.google.android.gms.auth.GoogleAuthException
                errors.put(email, if (needsSignIn) "Needs sign-in: open the app" else "Couldn't reach Google")
                if (needsSignIn) Notifier.needsSignIn(ctx, email)
            }
        }
        Prefs.get(ctx).edit()
            .putString(Prefs.KEY_EVENTS, newCache.toString())
            .putString(Prefs.KEY_SYNC_ERRORS, errors.toString())
            .putLong(Prefs.KEY_LAST_SYNC, now)
            .apply()
        AlarmScheduler.rescheduleAll(ctx)
    }

    private fun fetchAccount(ctx: Context, email: String, timeMin: Long, timeMax: Long): JSONArray {
        val scopes = listOf(GoogleAuth.SCOPE_CALENDAR, GoogleAuth.SCOPE_EMAIL)
        var token = GoogleAuth.getToken(ctx, email, scopes)
        return try {
            fetchWithToken(token, email, timeMin, timeMax)
        } catch (e: AuthException) {
            GoogleAuth.invalidate(ctx, token)
            token = GoogleAuth.getToken(ctx, email, scopes)
            fetchWithToken(token, email, timeMin, timeMax)
        }
    }

    private fun fetchWithToken(token: String, email: String, timeMin: Long, timeMax: Long): JSONArray {
        val out = JSONArray()
        val list = getJson("$BASE/users/me/calendarList?minAccessRole=owner&fields=items(id,primary,summary,backgroundColor)", token)
        val cals = list.optJSONArray("items") ?: JSONArray()
        for (i in 0 until cals.length()) {
            val cal = cals.getJSONObject(i)
            val calId = cal.optString("id")
            val calName = if (cal.optBoolean("primary")) "" else cal.optString("summary")
            val calColor = cal.optString("backgroundColor")
            if (calId.isBlank() || SKIP_CALENDAR.containsMatchIn(calId)) continue
            val url = "$BASE/calendars/${enc(calId)}/events?singleEvents=true&orderBy=startTime" +
                "&eventTypes=default&maxResults=2500" +
                "&timeMin=${enc(Instant.ofEpochMilli(timeMin).toString())}" +
                "&timeMax=${enc(Instant.ofEpochMilli(timeMax).toString())}" +
                "&fields=${enc("items(id,recurringEventId,summary,location,start,end,status,eventType,colorId,reminders(useDefault,overrides(minutes)),attendees(self,responseStatus))")}"
            val items = getJson(url, token).optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                toEvent(email, calName, calColor, items.getJSONObject(j))?.let { out.put(it) }
            }
        }
        return out
    }

    private fun toEvent(email: String, calName: String, calColor: String, e: JSONObject): JSONObject? {
        if (e.optString("status") == "cancelled") return null
        val type = e.optString("eventType", "default")
        if (type.isNotEmpty() && type != "default") return null
        val attendees = e.optJSONArray("attendees")
        if (attendees != null) {
            for (k in 0 until attendees.length()) {
                val a = attendees.getJSONObject(k)
                if (a.optBoolean("self") && a.optString("responseStatus") == "declined") return null
            }
        }
        val start = e.optJSONObject("start") ?: return null
        val allDay = start.has("date")
        val startMs = if (allDay) {
            LocalDate.parse(start.getString("date")).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } else {
            OffsetDateTime.parse(start.getString("dateTime")).toInstant().toEpochMilli()
        }
        val end = e.optJSONObject("end")
        val endMs = when {
            end == null -> startMs
            end.has("date") -> LocalDate.parse(end.getString("date")).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            end.has("dateTime") -> OffsetDateTime.parse(end.getString("dateTime")).toInstant().toEpochMilli()
            else -> startMs
        }
        val ev = JSONObject()
        ev.put("end", endMs)
        ev.put("email", email)
        ev.put("calendar", calName)
        ev.put("location", e.optString("location"))
        // Notifications set on the event itself in Google Calendar (minutes before start).
        val reminders = e.optJSONObject("reminders")
        val overrides = reminders?.optJSONArray("overrides")
        if (reminders != null && !reminders.optBoolean("useDefault", true) && overrides != null && overrides.length() > 0) {
            val mins = org.json.JSONArray()
            for (k in 0 until overrides.length()) mins.put(overrides.getJSONObject(k).optLong("minutes"))
            ev.put("reminders", mins)
        }
        ev.put("color", EVENT_COLORS[e.optString("colorId")] ?: calColor.ifBlank { "#039BE5" })
        ev.put("key", email + "|" + e.optString("id"))
        if (e.has("recurringEventId")) ev.put("seriesKey", email + "|S|" + e.optString("recurringEventId"))
        ev.put("title", e.optString("summary").ifBlank { "(No title)" })
        ev.put("start", startMs)
        ev.put("allDay", allDay)
        return ev
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun getJson(url: String, token: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Authorization", "Bearer $token")
        try {
            val code = conn.responseCode
            if (code == 401) throw AuthException()
            if (code !in 200..299) throw IOException("HTTP $code")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
