package com.soulcast.personalassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a reboot, app update or clock change, set the alarms again and fetch fresh events. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                AlarmScheduler.rescheduleAll(ctx)
                SyncWorker.schedule(ctx)
                SyncWorker.syncNow(ctx)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
