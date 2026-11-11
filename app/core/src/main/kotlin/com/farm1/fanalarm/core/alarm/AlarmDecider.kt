package com.farm1.fanalarm.core.alarm

import com.farm1.fanalarm.core.protocol.AckMsg
import com.farm1.fanalarm.core.protocol.AlarmMsg
import com.farm1.fanalarm.core.protocol.StatusMsg

/**
 * The single place that decides "should the phone ring / stop ringing" (PROTOCOL.md 5.2).
 *
 * Pure Kotlin, no Android, no clock: the caller passes `now` (epoch millis) with every event and
 * performs the returned [Effect]s. The caller must also send [Event.Tick] regularly (every few
 * seconds) so time-based rules (watchdog, settle window) can fire.
 */
class AlarmDecider(initial: DeciderState = DeciderState()) {

    var state: DeciderState = initial
        private set

    fun handle(event: Event, now: Long): List<Effect> {
        val fx = mutableListOf<Effect>()
        var s = state
        s = when (event) {
            Event.BrokerConnected -> s.copy(
                connected = true,
                connectedSince = now,
                disconnectedSince = null,
                brokerLostNotified = false,
                // Retained `online` is re-delivered on subscribe; count its 60 s from that receipt.
                online = null,
                offlineSince = null,
            )
            Event.BrokerDisconnected -> s.copy(
                connected = false,
                connectedSince = null,
                disconnectedSince = s.disconnectedSince ?: now,
            )
            is Event.Status -> onStatus(s, event.msg, now, fx)
            is Event.Online -> onOnline(s, event.online, now, fx)
            is Event.Alarm -> onAlarm(s, event.msg, now, fx)
            is Event.Ack -> onAck(s, event.msg, fx)
            is Event.LocalAck -> onLocalAck(s, event.target, event.by, now, fx)
            Event.Tick -> s
        }
        s = evaluate(s, now, fx)
        state = s
        return fx
    }

    private fun onStatus(s0: DeciderState, msg: StatusMsg, now: Long, fx: MutableList<Effect>): DeciderState {
        var s = s0
        if (s.status?.battLow == false && msg.battLow) {
            fx += Effect.Notify(Notice.BattLow(msg.batt))
            fx += Effect.History(HistoryEntry.BattLow(msg.batt))
        }

        // v2: an active alarm the board no longer reports (board rebooted) ends after N mismatching statuses.
        val a = s.alarm
        if (a != null && a.isActive && a.id !in s.staleIds) {
            val count = if (msg.alarmId != a.id) s.mismatchCount + 1 else 0
            if (count >= STALE_STATUS_COUNT) {
                val wasPending = s.isFarmAlarmPending()
                s = s.copy(staleIds = s.staleIds + a.id, mismatchCount = 0)
                fx += Effect.RememberStale(a.id)
                fx += Effect.History(HistoryEntry.StaleEnded(a))
                if (wasPending) fx += Effect.Notify(Notice.StaleEnded(a))
            } else {
                s = s.copy(mismatchCount = count)
            }
        }

        s = s.copy(status = msg, statusAt = now, boardSeenAt = now)
        // A status while the board is (retained-)offline is old news, not proof the board is back.
        if (s.online != false) s = boardBack(s, fx)
        return s
    }

    private fun onOnline(s: DeciderState, online: Boolean, now: Long, fx: MutableList<Effect>): DeciderState =
        if (online) {
            // Board publishes `online` right before its status (5.4); restart the status watchdog from here.
            boardBack(s.copy(online = true, offlineSince = null, boardSeenAt = now), fx)
        } else {
            if (s.online == false) s else s.copy(online = false, offlineSince = now)
        }

    private fun boardBack(s: DeciderState, fx: MutableList<Effect>): DeciderState {
        if (s.boardLost == BoardLostPhase.NONE) return s
        fx += Effect.Notify(Notice.BoardBack)
        fx += Effect.History(HistoryEntry.BoardBack)
        return s.copy(boardLost = BoardLostPhase.NONE)
    }

    private fun onAlarm(s: DeciderState, msg: AlarmMsg, now: Long, fx: MutableList<Effect>): DeciderState {
        val prev = s.alarm
        val sameId = prev?.id == msg.id
        if (sameId && prev.isActive && !msg.isActive) {
            fx += Effect.History(HistoryEntry.AlarmCleared(msg))
            if (msg.id !in s.staleIds) fx += Effect.Notify(Notice.Cleared(msg))
        }
        if (msg.isActive && !sameId && msg.id !in s.staleIds) {
            fx += Effect.History(HistoryEntry.AlarmStarted(msg))
        }
        // Any alarm message means the board knows this alarm right now → restart the stale count.
        return s.copy(alarm = msg, alarmAt = now, mismatchCount = 0)
    }

    private fun onAck(s: DeciderState, msg: AckMsg, fx: MutableList<Effect>): DeciderState {
        if (msg.alarmId in s.ackedIds) return s.copy(lastAck = msg) // e.g. our own ack echoed back
        val ringingAlarm = (s.ring as? Ring.Farm)?.alarm
        fx += Effect.History(HistoryEntry.Acked(msg.alarmId, msg.by, msg.ts))
        if (ringingAlarm?.id == msg.alarmId) {
            fx += Effect.Notify(Notice.AckedBy(ringingAlarm, msg.by, msg.ts))
        }
        return s.copy(lastAck = msg, ackedIds = s.ackedIds + msg.alarmId)
    }

    private fun onLocalAck(s: DeciderState, target: Ring, by: String, now: Long, fx: MutableList<Effect>): DeciderState =
        when (target) {
            is Ring.Farm -> {
                val id = target.alarm.id
                if (id in s.ackedIds) {
                    s
                } else {
                    val ack = AckMsg(alarmId = id, by = by, ts = now / 1000)
                    fx += Effect.PublishAck(ack)
                    fx += Effect.History(HistoryEntry.Acked(id, by, ack.ts))
                    s.copy(lastAck = ack, ackedIds = s.ackedIds + id)
                }
            }
            Ring.BoardLost ->
                if (s.boardLost == BoardLostPhase.RINGING) s.copy(boardLost = BoardLostPhase.ACKED) else s
        }

    private fun evaluate(s0: DeciderState, now: Long, fx: MutableList<Effect>): DeciderState {
        var s = s0

        val lostSince = s.disconnectedSince
        if (!s.connected && lostSince != null && !s.brokerLostNotified && now - lostSince >= BROKER_LOST_MS) {
            fx += Effect.Notify(Notice.BrokerLost)
            s = s.copy(brokerLostNotified = true)
        }

        if (s.boardLost == BoardLostPhase.NONE && s.isBoardLost(now)) {
            fx += Effect.History(HistoryEntry.BoardLost)
            s = s.copy(boardLost = BoardLostPhase.RINGING)
        }

        val pending = s.alarm?.takeIf { s.isFarmAlarmPending() }
        val alreadyRingingIt = pending != null && (s.ring as? Ring.Farm)?.alarm?.id == pending.id
        val settled = s.connectedSince.let { it == null || now - it >= SETTLE_MS }
        val target: Ring? = when {
            pending != null && (settled || alreadyRingingIt) -> Ring.Farm(pending)
            s.boardLost == BoardLostPhase.RINGING -> Ring.BoardLost
            else -> null
        }
        if (target != s.ring) {
            fx += Effect.SetRing(target)
            s = s.copy(ring = target)
        }
        return s
    }

    companion object {
        /** 5.2: no status for this long while connected → board lost. */
        const val STATUS_TIMEOUT_MS = 120_000L

        /** 5.2: retained/received "offline" for this long → board lost. */
        const val OFFLINE_TIMEOUT_MS = 60_000L

        /** 5.2: the app itself disconnected from the broker this long → plain notification. */
        const val BROKER_LOST_MS = 120_000L

        /** After (re)connecting, wait for the retained burst (ack may arrive after alarm) before ringing. */
        const val SETTLE_MS = 2_000L

        /** 5.2 (v2): mismatching statuses needed to treat an active alarm as stale. */
        const val STALE_STATUS_COUNT = 2
    }
}

data class DeciderState(
    val connected: Boolean = false,
    val connectedSince: Long? = null,
    val disconnectedSince: Long? = null,
    val brokerLostNotified: Boolean = false,
    val status: StatusMsg? = null,
    val statusAt: Long? = null,
    /** Last status or "online" from the board — the status watchdog counts from here. */
    val boardSeenAt: Long? = null,
    val online: Boolean? = null,
    val offlineSince: Long? = null,
    val alarm: AlarmMsg? = null,
    val alarmAt: Long? = null,
    val lastAck: AckMsg? = null,
    val ackedIds: Set<String> = emptySet(),
    /** Alarms judged stale (board rebooted). Seed from storage so an app restart does not re-ring them. */
    val staleIds: Set<String> = emptySet(),
    val mismatchCount: Int = 0,
    val boardLost: BoardLostPhase = BoardLostPhase.NONE,
    /** What is ringing right now (null = silent). */
    val ring: Ring? = null,
) {
    fun isFarmAlarmPending(): Boolean {
        val a = alarm ?: return false
        return a.isActive && a.id !in ackedIds && a.id !in staleIds
    }

    /** Active alarm that has not ended (acked or not). */
    fun liveAlarm(): AlarmMsg? = alarm?.takeIf { it.isActive && it.id !in staleIds }

    fun isBoardLost(now: Long): Boolean {
        val since = connectedSince ?: return false // watchdog only runs while we are connected
        val ref = maxOf(boardSeenAt ?: 0L, since)
        if (now - ref >= AlarmDecider.STATUS_TIMEOUT_MS) return true
        val off = offlineSince
        return online == false && off != null && now - off >= AlarmDecider.OFFLINE_TIMEOUT_MS
    }

    /**
     * The next moment a time-based rule could fire (watchdog, offline timeout, broker-lost, settle window),
     * strictly after [now]. The app schedules a wake-up for it so the rule fires even if the CPU is asleep.
     */
    fun nextDeadline(now: Long): Long? {
        val candidates = mutableListOf<Long>()
        val since = connectedSince
        if (since != null) {
            candidates += since + AlarmDecider.SETTLE_MS
            if (boardLost == BoardLostPhase.NONE) {
                candidates += maxOf(boardSeenAt ?: 0L, since) + AlarmDecider.STATUS_TIMEOUT_MS
                val off = offlineSince
                if (online == false && off != null) candidates += off + AlarmDecider.OFFLINE_TIMEOUT_MS
            }
        } else {
            val lost = disconnectedSince
            if (lost != null && !brokerLostNotified) candidates += lost + AlarmDecider.BROKER_LOST_MS
        }
        return candidates.filter { it > now }.minOrNull()
    }

    fun health(): Health = when {
        status?.fanFault == true || liveAlarm()?.isTest == false -> Health.FAULT
        boardLost != BoardLostPhase.NONE || online == false -> Health.LOST
        status == null -> Health.UNKNOWN
        else -> Health.OK
    }
}

enum class Health { OK, FAULT, LOST, UNKNOWN }

enum class BoardLostPhase { NONE, RINGING, ACKED }

sealed interface Ring {
    data class Farm(val alarm: AlarmMsg) : Ring
    data object BoardLost : Ring
}

sealed interface Event {
    data object BrokerConnected : Event
    data object BrokerDisconnected : Event
    data class Status(val msg: StatusMsg) : Event
    data class Online(val online: Boolean) : Event
    data class Alarm(val msg: AlarmMsg) : Event
    data class Ack(val msg: AckMsg) : Event

    /** The user pressed "รับทราบ" on this phone for the alarm they were shown. */
    data class LocalAck(val target: Ring, val by: String) : Event
    data object Tick : Event
}

sealed interface Effect {
    /** Start / update / stop (null) the full-screen alarm. Same [Ring] kind with new data = update. */
    data class SetRing(val ring: Ring?) : Effect
    data class PublishAck(val ack: AckMsg) : Effect
    data class Notify(val notice: Notice) : Effect
    data class History(val entry: HistoryEntry) : Effect
    data class RememberStale(val alarmId: String) : Effect
}

/** Plain (non-full-screen) notifications. */
sealed interface Notice {
    data class AckedBy(val alarm: AlarmMsg, val by: String, val ts: Long) : Notice
    data class Cleared(val alarm: AlarmMsg) : Notice
    data class StaleEnded(val alarm: AlarmMsg) : Notice
    data object BoardBack : Notice
    data class BattLow(val batt: Double?) : Notice
    data object BrokerLost : Notice
}

sealed interface HistoryEntry {
    data class AlarmStarted(val alarm: AlarmMsg) : HistoryEntry
    data class AlarmCleared(val alarm: AlarmMsg) : HistoryEntry
    data class Acked(val alarmId: String, val by: String, val ts: Long) : HistoryEntry
    data class StaleEnded(val alarm: AlarmMsg) : HistoryEntry
    data object BoardLost : HistoryEntry
    data object BoardBack : HistoryEntry
    data class BattLow(val batt: Double?) : HistoryEntry
}
