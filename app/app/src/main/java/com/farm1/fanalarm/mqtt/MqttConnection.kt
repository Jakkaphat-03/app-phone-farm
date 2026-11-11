package com.farm1.fanalarm.mqtt

import android.util.Log
import com.farm1.fanalarm.core.protocol.Topics
import com.farm1.fanalarm.data.FarmSettings
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.exceptions.ConnectionClosedException
import com.hivemq.client.mqtt.exceptions.ConnectionFailedException
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient
import com.hivemq.client.mqtt.mqtt3.exceptions.Mqtt3ConnAckException
import com.hivemq.client.mqtt.mqtt3.message.connect.connack.Mqtt3ConnAckReturnCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CompletionException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

sealed interface ConnState {
    data object Idle : ConnState
    data class Connecting(val attempt: Int) : ConnState
    data object Connected : ConnState
    data class Waiting(val retryAt: Long, val error: String?) : ConnState
}

/** Everything that comes out of the connection, in order, through one channel. */
sealed interface Incoming {
    /** CONNACK received; retained messages will follow. */
    data object Connected : Incoming

    /** All subscriptions done; safe to publish. */
    data object Ready : Incoming
    data object Disconnected : Incoming
    data class Message(val topic: String, val payload: String) : Incoming
}

/**
 * Holds one MQTT-over-TLS connection and keeps it alive: own reconnect loop with backoff
 * (1, 2, 4, 8, 16, 30 s), new clean session each time, re-subscribe → retained state flows in again.
 */
class MqttConnection(private val scope: CoroutineScope) {

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    val incoming = Channel<Incoming>(Channel.UNLIMITED)

    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    @Volatile private var client: Mqtt3AsyncClient? = null

    fun start(settings: FarmSettings) {
        stop()
        job = scope.launch { loop(settings) }
    }

    fun stop() {
        job?.cancel()
        job = null
        client?.disconnect()
        client = null
        _state.value = ConnState.Idle
    }

    /** Skip the backoff wait (e.g. network just came back, or user pressed "ลองใหม่"). */
    fun retryNow() {
        wakeUp.trySend(Unit)
    }

    /**
     * The phone switched network (WiFi ↔ 4G): the old TCP socket is usually dead but would only be
     * noticed after the keep-alive times out (~45 s). Drop it and reconnect on the new network now.
     */
    fun forceReconnect() {
        if (_state.value == ConnState.Connected) client?.disconnect()
        wakeUp.trySend(Unit)
    }

    /**
     * Round-trip check that the connection is really alive: UNSUBSCRIBE from a topic we never subscribed
     * to — the broker must answer UNSUBACK, and nothing changes. Also counts as client activity for the
     * broker's keep-alive timer.
     */
    suspend fun probe(): Boolean {
        val c = client ?: return false
        if (_state.value != ConnState.Connected) return false
        return try {
            withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                c.unsubscribeWith().topicFilter(PROBE_TOPIC).send().await()
                true
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "probe failed", e)
            false
        }
    }

    suspend fun publish(topic: String, payload: String, retain: Boolean): Boolean {
        val c = client ?: return false
        if (_state.value != ConnState.Connected) return false
        return try {
            withTimeoutOrNull(PUBLISH_TIMEOUT_MS) {
                c.publishWith()
                    .topic(topic)
                    .qos(MqttQos.AT_LEAST_ONCE)
                    .retain(retain)
                    .payload(payload.toByteArray(Charsets.UTF_8))
                    .send()
                    .await()
                true
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "publish $topic failed", e)
            false
        }
    }

    private suspend fun loop(s: FarmSettings) {
        var attempt = 0
        while (coroutineContext.isActive) {
            _state.value = ConnState.Connecting(attempt)
            val lost = CompletableDeferred<Throwable?>()
            val c = buildClient(s, s.clientId) { lost.complete(it) }
            client = c
            var error: String?
            try {
                connect(c, s)
                incoming.send(Incoming.Connected)
                for (topic in Topics.SUBSCRIBE_ORDER) {
                    c.subscribeWith()
                        .topicFilter(topic)
                        .qos(MqttQos.AT_LEAST_ONCE)
                        .callback { p ->
                            incoming.trySend(Incoming.Message(p.topic.toString(), String(p.payloadAsBytes, Charsets.UTF_8)))
                        }
                        .send()
                        .await()
                }
                attempt = 0
                _state.value = ConnState.Connected
                incoming.send(Incoming.Ready)
                Log.i(TAG, "connected to ${s.host}:${s.port}")
                error = describe(lost.await())
            } catch (e: CancellationException) {
                c.disconnect()
                throw e
            } catch (e: Throwable) {
                error = describe(e)
                c.disconnect()
            }
            Log.w(TAG, "connection lost: $error")
            client = null
            incoming.send(Incoming.Disconnected)
            val wait = BACKOFF_MS[minOf(attempt, BACKOFF_MS.lastIndex)]
            attempt++
            _state.value = ConnState.Waiting(System.currentTimeMillis() + wait, error)
            withTimeoutOrNull(wait) { wakeUp.receive() }
        }
    }

    companion object {
        private const val TAG = "MqttConnection"
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val PUBLISH_TIMEOUT_MS = 10_000L
        private const val PROBE_TIMEOUT_MS = 8_000L
        private const val PROBE_TOPIC = "farm1/app/probe"

        /** App side only (the board uses 30 s, PROTOCOL 3.1). Paired with the 60 s heartbeat wake-up. */
        private const val KEEP_ALIVE_S = 60
        private val BACKOFF_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 16_000, 30_000)

        private fun buildClient(s: FarmSettings, clientId: String, onLost: (Throwable?) -> Unit): Mqtt3AsyncClient =
            MqttClient.builder()
                .useMqttVersion3()
                .identifier(clientId)
                .serverHost(s.host)
                .serverPort(s.port)
                .sslWithDefaultConfig()
                .transportConfig()
                .socketConnectTimeout(10, TimeUnit.SECONDS)
                .mqttConnectTimeout(10, TimeUnit.SECONDS)
                .applyTransportConfig()
                .addDisconnectedListener { ctx -> onLost(ctx.cause) }
                .buildAsync()

        private suspend fun connect(c: Mqtt3AsyncClient, s: FarmSettings) {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                c.connectWith()
                    .cleanSession(true)
                    .keepAlive(KEEP_ALIVE_S)
                    .simpleAuth()
                    .username(s.username)
                    .password(s.password.toByteArray(Charsets.UTF_8))
                    .applySimpleAuth()
                    .send()
                    .await()
            } ?: throw SocketTimeoutException("connect timeout")
        }

        /** One-shot check for the "ทดสอบการเชื่อมต่อ" button. Returns null on success, else a Thai error. */
        suspend fun testConnection(s: FarmSettings): String? {
            // Different client id so the test does not kick the phone's real session off the broker.
            val c = buildClient(s, s.clientId + "-test") {}
            return try {
                connect(c, s)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                describe(e)
            } finally {
                runCatching { c.disconnect() }
            }
        }

        /** Human-readable Thai reason. */
        fun describe(t: Throwable?): String? {
            if (t == null) return null
            val chain = generateSequence(t) { it.cause }.take(10).toList()
            chain.firstNotNullOfOrNull { it as? Mqtt3ConnAckException }?.let { e ->
                return when (e.mqttMessage.returnCode) {
                    Mqtt3ConnAckReturnCode.BAD_USER_NAME_OR_PASSWORD,
                    Mqtt3ConnAckReturnCode.NOT_AUTHORIZED -> "ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง"
                    Mqtt3ConnAckReturnCode.IDENTIFIER_REJECTED -> "เซิร์ฟเวอร์ไม่รับ Client ID"
                    else -> "เซิร์ฟเวอร์ปฏิเสธ (${e.mqttMessage.returnCode})"
                }
            }
            return when {
                chain.any { it is UnknownHostException } -> "หาเซิร์ฟเวอร์ไม่เจอ — เช็คชื่อ host หรืออินเทอร์เน็ต"
                chain.any { it is SSLException } -> "เชื่อมต่อแบบเข้ารหัส (TLS) ไม่สำเร็จ — เช็ค host/port"
                chain.any { it is SocketTimeoutException } -> "หมดเวลารอเซิร์ฟเวอร์ — เน็ตช้าหรือ host/port ผิด"
                chain.any { it is ConnectException } -> "ต่อเซิร์ฟเวอร์ไม่ได้ — เช็ค host/port หรืออินเทอร์เน็ต"
                chain.any { it is ConnectionClosedException } -> "เซิร์ฟเวอร์ตัดการเชื่อมต่อ"
                chain.any { it is ConnectionFailedException } -> "เชื่อมต่อไม่สำเร็จ — เช็คอินเทอร์เน็ต"
                else -> (chain.firstOrNull { it !is CompletionException } ?: t).let { it.message ?: it.javaClass.simpleName }
            }
        }
    }
}
