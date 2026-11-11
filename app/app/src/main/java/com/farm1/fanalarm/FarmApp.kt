package com.farm1.fanalarm

import android.app.Application
import com.farm1.fanalarm.alarm.PhoneAlerts
import com.farm1.fanalarm.data.HistoryRepository
import com.farm1.fanalarm.data.SettingsRepository
import com.farm1.fanalarm.monitor.FarmMonitor
import com.farm1.fanalarm.service.Channels
import com.farm1.fanalarm.service.WatchdogAlarm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FarmApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: SettingsRepository
        private set
    lateinit var history: HistoryRepository
        private set
    lateinit var monitor: FarmMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        Channels.create(this)
        settings = SettingsRepository(this)
        history = HistoryRepository(this)
        monitor = FarmMonitor(appScope, settings, PhoneAlerts(this), history) { at -> WatchdogAlarm.schedule(this, at) }
        monitor.start()
    }

    companion object {
        lateinit var instance: FarmApp
            private set
    }
}
