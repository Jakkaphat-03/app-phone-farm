package com.farm1.fanalarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.farm1.fanalarm.FarmApp

/**
 * Wakes the phone at the next decider deadline (e.g. "120 s without status") or the 1-minute heartbeat,
 * whichever is first — even in Doze — so a sleeping CPU cannot delay an alarm or hide a dead connection.
 */
object WatchdogAlarm {
    /** Fire a little after the deadline so the `>=` comparison is surely true. */
    private const val SLACK_MS = 250L

    fun schedule(context: Context, atEpochMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 20, Intent(context, WatchdogReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (atEpochMs == null) {
            am.cancel(pi)
            return
        }
        val at = atEpochMs + SLACK_MS
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The system keeps the CPU awake until finish(); evaluate the rules before letting it sleep.
        val pending = goAsync()
        FarmApp.instance.monitor.tickNow { pending.finish() }
    }
}
