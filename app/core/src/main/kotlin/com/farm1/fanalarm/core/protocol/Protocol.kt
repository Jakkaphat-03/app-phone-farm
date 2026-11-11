package com.farm1.fanalarm.core.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Topics from PROTOCOL.md section 3. */
object Topics {
    const val ONLINE = "farm1/device/online"
    const val STATUS = "farm1/device/status"
    const val ALARM = "farm1/device/alarm"
    const val ACK = "farm1/alarm/ack"
    const val CMD = "farm1/device/cmd"

    /**
     * Subscribe order matters: ack before alarm (so a retained ack is known before a retained
     * active alarm), online before status (so a stale retained status is not taken as "board back").
     */
    val SUBSCRIBE_ORDER = listOf(ACK, ALARM, ONLINE, STATUS)
}

const val PROTOCOL_VERSION = 1

/** PROTOCOL.md 4.1 */
@Serializable
data class StatusMsg(
    val v: Int = PROTOCOL_VERSION,
    val ts: Long = 0,
    val seq: Long = 0,
    val fanFault: Boolean = false,
    val sirenOn: Boolean = false,
    val switchOff: Boolean = false,
    val batt: Double? = null,
    val battLow: Boolean = false,
    val powerLikelyOut: Boolean = false,
    val alarmId: String? = null,
    val rssi: Int? = null,
    val uptime: Long? = null,
    val fw: String? = null,
)

/** PROTOCOL.md 4.2 */
@Serializable
data class AlarmMsg(
    val v: Int = PROTOCOL_VERSION,
    val id: String,
    val type: String = TYPE_FAN_STOP,
    val state: String,
    val startedAt: Long = 0,
    val clearedAt: Long? = null,
    val sirenOn: Boolean = false,
    val switchOff: Boolean = false,
    val powerLikelyOut: Boolean = false,
    val batt: Double? = null,
) {
    val isActive: Boolean get() = state == STATE_ACTIVE
    val isTest: Boolean get() = type == TYPE_TEST

    companion object {
        const val TYPE_FAN_STOP = "FAN_STOP"
        const val TYPE_TEST = "TEST"
        const val STATE_ACTIVE = "active"
        const val STATE_CLEARED = "cleared"
    }
}

/** PROTOCOL.md 4.3 */
@Serializable
data class AckMsg(
    val v: Int = PROTOCOL_VERSION,
    val alarmId: String,
    val by: String = "",
    val ts: Long = 0,
)

/** PROTOCOL.md 4.4 */
@Serializable
data class CmdMsg(
    val v: Int = PROTOCOL_VERSION,
    val cmd: String,
) {
    companion object {
        const val TEST = "test"
        const val PING = "ping"
    }
}

/** Parsing never throws: a malformed message is dropped (returns null). Unknown fields are ignored. */
object ProtocolJson {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        isLenient = true
    }

    fun parseStatus(payload: String): StatusMsg? = runCatching { json.decodeFromString<StatusMsg>(payload) }.getOrNull()
    fun parseAlarm(payload: String): AlarmMsg? = runCatching { json.decodeFromString<AlarmMsg>(payload) }.getOrNull()
    fun parseAck(payload: String): AckMsg? = runCatching { json.decodeFromString<AckMsg>(payload) }.getOrNull()

    /** `farm1/device/online` is plain text: "online" / "offline". Returns null for anything else. */
    fun parseOnline(payload: String): Boolean? = when (payload.trim().lowercase()) {
        "online" -> true
        "offline" -> false
        else -> null
    }

    fun encode(ack: AckMsg): String = json.encodeToString(AckMsg.serializer(), ack)
    fun encode(cmd: CmdMsg): String = json.encodeToString(CmdMsg.serializer(), cmd)
}
