package com.farm1.fanalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.farm1.fanalarm.FarmApp

/** "รับทราบ" button on the alarm notification itself (no need to open the alarm screen). */
class AckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        FarmApp.instance.monitor.acknowledgeAlarm(intent.getStringExtra(EXTRA_ALARM_ID))
    }

    companion object {
        /** null = the "board lost" alarm. */
        const val EXTRA_ALARM_ID = "alarm_id"
    }
}
