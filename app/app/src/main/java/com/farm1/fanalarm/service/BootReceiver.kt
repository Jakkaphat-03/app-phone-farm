package com.farm1.fanalarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts monitoring after the phone boots and after the app is updated (installing a new APK stops it). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON", // some OEM ROMs send this instead
            -> MonitorService.start(context)
        }
    }
}
