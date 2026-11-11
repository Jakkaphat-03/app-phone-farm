package com.farm1.fanalarm.service

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.R
import com.farm1.fanalarm.monitor.SummaryKind
import com.farm1.fanalarm.mqtt.ConnState
import com.farm1.fanalarm.monitor.summarize
import com.farm1.fanalarm.ui.MainActivity
import com.farm1.fanalarm.ui.clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the process (and so the MQTT connection held by FarmMonitor) alive at all times,
 * with a small persistent notification such as "ปกติ · อัปเดต 16:40".
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastText = "กำลังเริ่มทำงาน…"

    /**
     * The CPU is allowed to sleep (battery); WatchdogAlarm wakes it every minute. While a (re)connect
     * is in progress we keep it awake briefly, or the TLS handshake could stall halfway.
     */
    private val connectLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farm:connect")
            .apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        val monitor = FarmApp.instance.monitor
        monitor.start()
        watchNetwork()
        scope.launch {
            monitor.connection.collect { state ->
                if (state is ConnState.Connecting) connectLock.acquire(CONNECT_LOCK_MS)
                else if (connectLock.isHeld) connectLock.release()
            }
        }
        scope.launch {
            combine(monitor.decision, monitor.connection) { d, conn ->
                val s = summarize(d, conn)
                when (s.kind) {
                    SummaryKind.OK -> "ปกติ · อัปเดต ${clock(d.statusAt ?: System.currentTimeMillis())}"
                    else -> s.title
                }
            }.distinctUntilChanged().collect { text ->
                lastText = text
                notifySafely(build(text))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must be called again on every start request, or Android kills us for not going foreground in time.
        goForeground()
        return START_STICKY
    }

    /** User swiped the app away from recents: on aggressive ROMs this can take the service with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleRestart(this, 2_000)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        scope.cancel()
        if (connectLock.isHeld) connectLock.release()
        super.onDestroy()
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(lastText), type)
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, Channels.STATUS)
            .setSmallIcon(R.drawable.ic_stat_fan)
            .setContentTitle(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifySafely(n: Notification) {
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, n)
        } catch (e: SecurityException) {
            // No POST_NOTIFICATIONS yet: the service keeps running, only the text is not shown.
        }
    }

    /** WiFi ↔ 4G: reconnect immediately on the new network instead of waiting for the keep-alive to fail. */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = null
            private var first = true

            override fun onAvailable(network: Network) {
                val changed = current != network
                current = network
                if (first) {
                    first = false // the callback fires once right away for the network we already use
                    FarmApp.instance.monitor.retryNow()
                } else if (changed) {
                    Log.i(TAG, "network changed → reconnect")
                    FarmApp.instance.monitor.onNetworkChanged()
                }
            }

            override fun onLost(network: Network) {
                if (current == network) current = null
            }
        }
        cm.registerDefaultNetworkCallback(cb)
        networkCallback = cb
    }

    companion object {
        private const val TAG = "MonitorService"
        private const val NOTIFICATION_ID = 1
        private const val CONNECT_LOCK_MS = 30_000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
            } catch (e: IllegalStateException) {
                // Android 12+ may refuse a background start; an exact alarm is allowed to start us.
                Log.w(TAG, "start refused, scheduling restart", e)
                scheduleRestart(context, 1_000)
            }
        }

        fun scheduleRestart(context: Context, delayMs: Long) {
            val am = context.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getForegroundService(
                context, 1, Intent(context, MonitorService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val at = SystemClock.elapsedRealtime() + delayMs
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        }
    }
}
