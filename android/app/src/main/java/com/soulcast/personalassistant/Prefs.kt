package com.soulcast.personalassistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Small wrapper around SharedPreferences. Everything the alarms need survives app close and reboot. */
object Prefs {
    private const val FILE = "personal_assistant"
    const val KEY_CONFIG = "config"            // JSON from the web page: accounts, reminderMinutes, snoozeMinutes, alarmOff
    const val KEY_EVENTS = "events"            // JSON: email -> [event]
    const val KEY_ONE_OFFS = "one_offs"        // JSON array of snoozes and test alarms
    const val KEY_SCHEDULED = "scheduled"      // JSON array of the alarms currently set with AlarmManager
    const val KEY_SCHEDULED_COUNT = "scheduled_count"
    const val KEY_LAST_SYNC = "last_sync"
    const val KEY_SYNC_ERRORS = "sync_errors"  // JSON: email -> message
    const val KEY_ASKED_NOTIF = "asked_notifications"

    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun obj(ctx: Context, key: String): JSONObject =
        try { JSONObject(get(ctx).getString(key, null) ?: "{}") } catch (e: Exception) { JSONObject() }

    fun arr(ctx: Context, key: String): JSONArray =
        try { JSONArray(get(ctx).getString(key, null) ?: "[]") } catch (e: Exception) { JSONArray() }

    fun put(ctx: Context, key: String, value: String) { get(ctx).edit().putString(key, value).apply() }

    fun accounts(ctx: Context): List<String> {
        val a = obj(ctx, KEY_CONFIG).optJSONArray("accounts") ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
    }
}
