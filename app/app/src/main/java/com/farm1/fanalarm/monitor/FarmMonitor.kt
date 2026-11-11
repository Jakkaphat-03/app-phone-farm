package com.farm1.fanalarm.monitor

import android.util.Log
import com.farm1.fanalarm.core.alarm.AlarmDecider
import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.Effect
import com.farm1.fanalarm.core.alarm.Event
import com.farm1.fanalarm.core.alarm.Ring
import com.farm1.fanalarm.core.protocol.AckMsg
import com.farm1.fanalarm.core.protocol.CmdMsg
import com.farm1.fanalarm.core.protocol.ProtocolJson
import com.farm1.fanalarm.core.protocol.Topics
import com.farm1.fanalarm.data.FarmSettings
import com.farm1.fanalarm.data.HistoryRepository
import com.farm1.fanalarm.data.SettingsRepository
import com.farm1.fanalarm.mqtt.ConnState
import com.farm1.fanalarm.mqtt.Incoming
import com.farm1.fanalarm.mqtt.MqttConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Glue between the MQTT connection and [AlarmDecider]. All decider calls run on one
 * single-threaded dispatcher so events are processed strictly in arrival order.
 *
 * Step 2: lives in the Application. Step 3 moves its lifetime under a foreground service.
 */
class FarmMonitor(
    private val scope: CoroutineScope,
    private val settingsRepo: SettingsRepository,
    private val alerts: Alerts,
    private val history: HistoryRepository,
    /** Schedule a CPU wake-up at this epoch-ms time (null = cancel). See WatchdogAlarm. */
    private val scheduleWakeUp: (Long?) -> Unit,
) {
    private var scheduledWakeUp: Long? = null
    private var nextHeartbeat = Long.MAX_VALUE
    private var lastPrune = 0L
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val mqtt = MqttConnection(scope)
    private lateinit var decider: AlarmDecider
    private val pendingAcks = ArrayDeque<AckMsg>()
    private var deviceName = ""

    private val _decision = MutableStateFlow(DeciderState())
    val decision: StateFlow<DeciderState> = _decision.asStateFlow()
    val connection: StateFlow<ConnState> = mqtt.state

    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch(worker) {
            settingsRepo.ensureClientId()
            decider = AlarmDecider(DeciderState(staleIds = settingsRepo.staleAlarmIds()))
            nextHeartbeat = System.currentTimeMillis() + HEARTBEAT_MS
            lastPrune = System.currentTimeMillis()
            history.prune(lastPrune)
            handle(Event.BrokerDisconnected)

            launch { processIncoming() }
            launch {
                while (true) {
                    delay(TICK_MS)
                    handle(Event.Tick)
                }
            }
            launch {
                settingsRepo.settings
                    .map { it.copy(deviceName = "") to it.deviceName }
                    .distinctUntilChanged()
                    .collect { (conn, name) ->
                        deviceName = name
                        if (conn != current) {
                            current = conn
                            if (conn.isComplete) mqtt.start(conn) else mqtt.stop()
                        }
                    }
            }
        }
    }

    private var current: FarmSettings? = null

    /**
     * Called by the wake-up alarm (heartbeat every [HEARTBEAT_MS], or a decider deadline) while the CPU
     * may otherwise be asleep: evaluate time rules, then prove the MQTT connection is really alive —
     * timers inside the MQTT client stop while the CPU sleeps, so a dead socket can go unnoticed.
     * [onDone] lets the CPU sleep again.
     */
    fun tickNow(onDone: () -> Unit) {
        if (!started) return onDone()
        scope.launch(worker) {
            try {
                val now = System.currentTimeMillis()
                if (now >= nextHeartbeat - HEARTBEAT_EARLY_MS) {
                    nextHeartbeat = now + HEARTBEAT_MS
                    if (now - lastPrune > PRUNE_EVERY_MS) {
                        lastPrune = now
                        history.prune(now)
                    }
                    handle(Event.Tick)
                    if (mqtt.state.value == ConnState.Connected) {
                        val ok = mqtt.probe()
                        Log.i(TAG, "heartbeat probe ok=$ok")
                        if (!ok) {
                            Log.w(TAG, "heartbeat probe failed → reconnect")
                            mqtt.forceReconnect()
                        }
                    } else {
                        mqtt.retryNow()
                    }
                } else {
                    handle(Event.Tick) // a decider deadline, not a heartbeat
                }
            } finally {
                onDone()
            }
        }
    }

    fun retryNow() = mqtt.retryNow()

    fun onNetworkChanged() = mqtt.forceReconnect()

    /** From the notification button: [alarmId] null = the "board lost" alarm. */
    fun acknowledgeAlarm(alarmId: String?) {
        scope.launch(worker) {
            val s = decider.state
            val target = if (alarmId == null) {
                Ring.BoardLost.takeIf { s.ring == Ring.BoardLost }
            } else {
                s.alarm?.takeIf { it.id == alarmId }?.let(Ring::Farm)
            }
            if (target != null) handle(Event.LocalAck(target, deviceName))
        }
    }

    fun acknowledge(target: Ring) {
        scope.launch(worker) { handle(Event.LocalAck(target, deviceName)) }
    }

    /** Sends `cmd: test` (PROTOCOL 4.4). Returns false if not connected. */
    suspend fun sendTestCommand(): Boolean =
        mqtt.publish(Topics.CMD, ProtocolJson.encode(CmdMsg(cmd = CmdMsg.TEST)), retain = false)

    private suspend fun processIncoming() {
        for (msg in mqtt.incoming) {
            when (msg) {
                Incoming.Connected -> handle(Event.BrokerConnected)
                Incoming.Disconnected -> handle(Event.BrokerDisconnected)
                Incoming.Ready -> {
                    flushAcks()
                    // The settle window ends 2 s after connect; make sure we evaluate right then.
                    scope.launch(worker) {
                        delay(AlarmDecider.SETTLE_MS + 100)
                        handle(Event.Tick)
                    }
                }
                is Incoming.Message -> toEvent(msg)?.let { handle(it) }
                    ?: Log.w(TAG, "ignored ${msg.topic}: ${msg.payload.take(200)}")
            }
        }
    }

    private fun toEvent(m: Incoming.Message): Event? = when (m.topic) {
        Topics.STATUS -> ProtocolJson.parseStatus(m.payload)?.let(Event::Status)
        Topics.ALARM -> ProtocolJson.parseAlarm(m.payload)?.let(Event::Alarm)
        Topics.ACK -> ProtocolJson.parseAck(m.payload)?.let(Event::Ack)
        Topics.ONLINE -> ProtocolJson.parseOnline(m.payload)?.let(Event::Online)
        else -> null
    }

    private suspend fun handle(event: Event) {
        if (!::decider.isInitialized) return // a wake-up/ack raced the startup; the startup tick covers it
        val now = System.currentTimeMillis()
        val effects = decider.handle(event, now)
        _decision.value = decider.state
        // One wake-up alarm: whichever comes first, the next rule deadline or the next heartbeat.
        val wakeAt = minOf(decider.state.nextDeadline(now) ?: Long.MAX_VALUE, nextHeartbeat)
        if (wakeAt != scheduledWakeUp) {
            scheduledWakeUp = wakeAt
            scheduleWakeUp(wakeAt)
        }
        for (e in effects) perform(e)
    }

    private suspend fun perform(e: Effect) {
        Log.i(TAG, "effect $e")
        when (e) {
            is Effect.PublishAck -> {
                pendingAcks.addLast(e.ack)
                flushAcks()
            }
            is Effect.RememberStale -> settingsRepo.addStaleAlarmId(e.alarmId)
            is Effect.SetRing -> alerts.setRing(e.ring, decider.state)
            is Effect.Notify -> alerts.notify(e.notice)
            is Effect.History -> history.record(e.entry, System.currentTimeMillis())
        }
    }

    /** Acks pressed while offline are kept and sent as soon as the broker is reachable again. */
    private suspend fun flushAcks() {
        while (pendingAcks.isNotEmpty()) {
            val ack = pendingAcks.first()
            if (!mqtt.publish(Topics.ACK, ProtocolJson.encode(ack), retain = true)) return
            pendingAcks.removeFirst()
        }
    }

    companion object {
        private const val TAG = "FarmMonitor"
        private const val TICK_MS = 5_000L

        /**
         * CPU wake-up period while the screen is off. Must stay below 1.5 × the MQTT keep-alive (60 s → 90 s)
         * so the probe keeps the broker from dropping us, and ≥ 50 s to fit Android's quota of 72
         * allow-while-idle alarms per hour in Doze.
         */
        const val HEARTBEAT_MS = 60_000L
        private const val HEARTBEAT_EARLY_MS = 5_000L
        private const val PRUNE_EVERY_MS = 24L * 60 * 60 * 1000

        suspend fun testConnection(s: FarmSettings): String? =
            withContext(Dispatchers.IO) { MqttConnection.testConnection(s) }
    }
}
