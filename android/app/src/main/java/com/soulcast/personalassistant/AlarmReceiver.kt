package com.soulcast.personalassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Fired by AlarmManager at alarm time: starts the ringing service. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val ring = Intent(ctx, AlarmService::class.java).setAction(AlarmService.ACTION_RING)
        intent.extras?.let { ring.putExtras(it) }
        ContextCompat.startForegroundService(ctx, ring)
    }
}
