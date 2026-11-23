package com.farm1.fanalarm.core.alarm

import com.farm1.fanalarm.core.protocol.AckMsg
import com.farm1.fanalarm.core.protocol.AlarmMsg
import com.farm1.fanalarm.core.protocol.StatusMsg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmDeciderTest {

    private var now = 1_000_000L
    private lateinit var d: AlarmDecider
    private val fx = mutableListOf<Effect>()

    private fun start(initial: DeciderState = DeciderState()) {
        d = AlarmDecider(initial)
        send(Event.BrokerConnected)
    }

    private fun send(e: Event): List<Effect> = d.handle(e, now).also { fx += it }
    private fun advance(ms: Long) {
        now += ms
        send(Event.Tick)
    }

    private fun active(id: String, type: String = AlarmMsg.TYPE_FAN_STOP, sirenOn: Boolean = true) =
        AlarmMsg(id = id, type = type, state = AlarmMsg.STATE_ACTIVE, startedAt = 1, sirenOn = sirenOn)

    private fun cleared(id: String) = AlarmMsg(id = id, state = AlarmMsg.STATE_CLEARED, startedAt = 1, clearedAt = 2)
    private fun status(alarmId: String? = null, battLow: Boolean = false) =
        StatusMsg(ts = 1, fanFault = alarmId != null, alarmId = alarmId, battLow = battLow)

    private val ring get() = d.state.ring
    private inline fun <reified T : Notice> notices() = fx.filterIsInstance<Effect.Notify>().map { it.notice }.filterIsInstance<T>()

    // ---------- 5.2 rule 1: active alarm without matching ack → ring ----------

    @Test fun activeAlarmWithoutAck_ringsAfterSettle() {
        start()
        send(Event.Alarm(active("b17-3")))
        assertNull("must wait for retained burst", ring)
        advance(AlarmDecider.SETTLE_MS)
        assertEquals(Ring.Farm(active("b17-3")), ring)
    }

    @Test fun alarmArrivingLaterThanSettle_ringsImmediately() {
        start()
        advance(10_000)
        send(Event.Alarm(active("b17-3")))
        assertTrue(ring is Ring.Farm)
    }

    @Test fun retainedAckMatchingId_doesNotRing_evenIfAckArrivesAfterAlarm() {
        start()
        send(Event.Alarm(active("b17-3")))
        send(Event.Ack(AckMsg(alarmId = "b17-3", by = "พ่อ", ts = 5)))
        advance(AlarmDecider.SETTLE_MS)
        assertNull(ring)
        assertTrue(fx.none { it is Effect.SetRing })
    }

    @Test fun ackForOlderAlarm_stillRings() {
        start()
        send(Event.Ack(AckMsg(alarmId = "b17-2", by = "พ่อ")))
        send(Event.Alarm(active("b17-3")))
        advance(AlarmDecider.SETTLE_MS)
        assertTrue(ring is Ring.Farm)
    }

    @Test fun newAlarmIdAfterAckedOne_ringsAgain() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Ack(AckMsg(alarmId = "b17-3", by = "พ่อ")))
        assertNull(ring)
        send(Event.Alarm(cleared("b17-3")))
        send(Event.Alarm(active("b17-4")))
        assertEquals("b17-4", (ring as Ring.Farm).alarm.id)
    }

    @Test fun testAlarm_ringsLikeRealOne() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-5", type = AlarmMsg.TYPE_TEST, sirenOn = false)))
        assertTrue((ring as Ring.Farm).alarm.isTest)
        assertEquals("TEST alarm must not show red", Health.UNKNOWN, d.state.health())
    }

    @Test fun alarmUpdateWithSameId_updatesRingWithoutStopping() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3", sirenOn = true)))
        fx.clear()
        send(Event.Alarm(active("b17-3", sirenOn = false).copy(switchOff = true)))
        val set = fx.filterIsInstance<Effect.SetRing>().single()
        assertTrue((set.ring as Ring.Farm).alarm.switchOff)
        assertTrue(fx.none { it is Effect.History }) // not a new alarm
    }

    @Test fun keepsRingingWhileAppIsDisconnected() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.BrokerDisconnected)
        advance(10 * 60_000)
        assertTrue(ring is Ring.Farm)
    }

    @Test fun reconnectWithSameRetainedAlarm_keepsRingingWithoutGap() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.BrokerDisconnected)
        send(Event.BrokerConnected)
        send(Event.Alarm(active("b17-3")))
        assertTrue("already ringing → no settle pause", ring is Ring.Farm)
        assertEquals(1, fx.filterIsInstance<Effect.SetRing>().size)
    }

    // ---------- stop: ack ----------

    @Test fun ackFromOtherPhone_stopsAndShowsWho() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Ack(AckMsg(alarmId = "b17-3", by = "มือถือแม่", ts = 99)))
        assertNull(ring)
        assertEquals("มือถือแม่", notices<Notice.AckedBy>().single().by)
    }

    @Test fun localAck_publishesRetainedAckAndStops_echoIgnored() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.LocalAck(ring!!, "มือถือพ่อ"))
        assertNull(ring)
        val ack = fx.filterIsInstance<Effect.PublishAck>().single().ack
        assertEquals("b17-3", ack.alarmId)
        assertEquals("มือถือพ่อ", ack.by)
        assertEquals(now / 1000, ack.ts)

        fx.clear()
        send(Event.Ack(ack)) // our own retained ack comes back
        assertTrue(fx.isEmpty())
        // Board keeps re-sending the active alarm every 30 s — must stay silent.
        advance(30_000); send(Event.Alarm(active("b17-3")))
        assertNull(ring)
    }

    @Test fun localAckForOldAlarm_doesNotAckNewerOne() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        val shown = ring!!
        send(Event.Alarm(active("b17-4"))) // new alarm before user pressed the button
        send(Event.LocalAck(shown, "พ่อ"))
        assertEquals("b17-4", (ring as Ring.Farm).alarm.id)
    }

    // ---------- stop: cleared ----------

    @Test fun cleared_stopsAndNotifies() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Alarm(cleared("b17-3")))
        assertNull(ring)
        assertEquals("b17-3", notices<Notice.Cleared>().single().alarm.id)
    }

    @Test fun retainedClearedOnStartup_noNotification() {
        start()
        send(Event.Alarm(cleared("b17-3")))
        advance(5_000)
        assertNull(ring)
        assertTrue(notices<Notice.Cleared>().isEmpty())
    }

    // ---------- stop: stale alarm after board reboot (v2) ----------

    @Test fun twoMismatchingStatuses_endStaleAlarm() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Status(status(alarmId = null)))
        assertTrue("one status is not enough", ring is Ring.Farm)
        advance(30_000)
        send(Event.Status(status(alarmId = null)))
        assertNull(ring)
        assertEquals("b17-3", notices<Notice.StaleEnded>().single().alarm.id)
        assertEquals("b17-3", fx.filterIsInstance<Effect.RememberStale>().single().alarmId)
        // Retained stale alarm re-delivered later must not ring again.
        send(Event.Alarm(active("b17-3")))
        assertNull(ring)
    }

    @Test fun matchingStatusResetsMismatchCount() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Status(status(alarmId = null)))
        send(Event.Status(status(alarmId = "b17-3")))
        send(Event.Status(status(alarmId = null)))
        assertTrue(ring is Ring.Farm)
    }

    @Test fun repeatedAlarmMessageResetsMismatchCount() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Status(status(alarmId = null)))
        send(Event.Alarm(active("b17-3")))
        send(Event.Status(status(alarmId = null)))
        assertTrue(ring is Ring.Farm)
    }

    @Test fun statusBeforeAlarmDoesNotCount() {
        start(); advance(5_000)
        send(Event.Status(status(alarmId = null)))
        send(Event.Alarm(active("b17-3")))
        send(Event.Status(status(alarmId = null)))
        assertTrue(ring is Ring.Farm)
    }

    @Test fun staleIdSeededFromStorage_doesNotRingAfterAppRestart() {
        start(DeciderState(staleIds = setOf("b17-3")))
        send(Event.Alarm(active("b17-3")))
        advance(5_000)
        assertNull(ring)
        assertEquals(Health.UNKNOWN, d.state.health())
    }

    @Test fun staleAlarmThatWasAcked_noNotification() {
        start(); advance(5_000)
        send(Event.Alarm(active("b17-3")))
        send(Event.Ack(AckMsg(alarmId = "b17-3", by = "พ่อ")))
        send(Event.Status(status())); send(Event.Status(status()))
        assertTrue(notices<Notice.StaleEnded>().isEmpty())
        assertEquals(1, fx.filterIsInstance<Effect.RememberStale>().size)
    }

    // ---------- 5.2 rule 2: board lost ----------

    @Test fun noStatusFor120s_ringsBoardLost() {
        start()
        send(Event.Online(true))
        send(Event.Status(status()))
        advance(AlarmDecider.STATUS_TIMEOUT_MS - 1_000)
        assertNull(ring)
        advance(1_000)
        assertEquals(Ring.BoardLost, ring)
    }

    @Test fun statusEvery30s_neverLost() {
        start()
        repeat(20) { send(Event.Status(status())); advance(30_000) }
        assertNull(ring)
    }

    @Test fun watchdogPausedWhileAppDisconnected() {
        start()
        send(Event.Status(status()))
        send(Event.BrokerDisconnected)
        advance(10 * 60_000)
        assertNull(ring)
        // After reconnect, 120 s counts from the reconnect, not from the old status.
        send(Event.BrokerConnected)
        advance(60_000)
        assertNull(ring)
        advance(60_000)
        assertEquals(Ring.BoardLost, ring)
    }

    @Test fun offlineFor60s_ringsBoardLost() {
        start()
        send(Event.Status(status()))
        send(Event.Online(false))
        advance(59_000)
        assertNull(ring)
        advance(1_000)
        assertEquals(Ring.BoardLost, ring)
    }

    @Test fun offlineThenOnlineWithin60s_noRing() {
        start()
        send(Event.Status(status()))
        send(Event.Online(false))
        advance(30_000)
        send(Event.Online(true)); send(Event.Status(status()))
        advance(40_000)
        assertNull(ring)
    }

    @Test fun boardLostAck_noReRingUntilBoardReturns_thenNewIncidentRings() {
        start()
        send(Event.Online(false))
        advance(60_000)
        send(Event.LocalAck(Ring.BoardLost, "พ่อ"))
        assertNull(ring)
        assertTrue("board-lost ack is local only", fx.none { it is Effect.PublishAck })
        advance(60 * 60_000)
        assertNull("same incident must not re-ring", ring)

        send(Event.Online(true))
        send(Event.Status(status()))
        assertEquals(1, notices<Notice.BoardBack>().size)
        assertEquals(Health.OK, d.state.health())

        send(Event.Online(false))
        advance(60_000)
        assertEquals("new incident", Ring.BoardLost, ring)
    }

    @Test fun boardBack_stopsBoardLostRing() {
        start()
        advance(AlarmDecider.STATUS_TIMEOUT_MS)
        assertEquals(Ring.BoardLost, ring)
        send(Event.Status(status()))
        assertNull(ring)
    }

    @Test fun retainedStatusWhileOffline_isNotBoardBack() {
        start()
        send(Event.Online(false))
        advance(60_000)
        send(Event.LocalAck(Ring.BoardLost, "พ่อ"))
        // App reconnects: retained offline then retained (old) status are re-delivered.
        send(Event.BrokerDisconnected); send(Event.BrokerConnected)
        send(Event.Online(false))
        send(Event.Status(status()))
        advance(60_000)
        assertNull("still the same acked incident", ring)
        assertTrue(notices<Notice.BoardBack>().isEmpty())
    }

    @Test fun farmAlarmHasPriorityOverBoardLost() {
        start()
        send(Event.Alarm(active("b17-3")))
        send(Event.Online(false))
        advance(60_000)
        assertTrue(ring is Ring.Farm)
        send(Event.Ack(AckMsg(alarmId = "b17-3", by = "แม่")))
        assertEquals(Ring.BoardLost, ring)
    }

    // ---------- wake-up scheduling (step 5) ----------

    @Test fun nextDeadline_followsStatusWatchdog() {
        start()
        val t0 = now
        assertEquals(t0 + AlarmDecider.SETTLE_MS, d.state.nextDeadline(now))
        advance(5_000)
        send(Event.Status(status()))
        assertEquals(now + AlarmDecider.STATUS_TIMEOUT_MS, d.state.nextDeadline(now))
    }

    @Test fun nextDeadline_offlineIsEarlier() {
        start(); advance(5_000)
        send(Event.Status(status()))
        send(Event.Online(false))
        assertEquals(now + AlarmDecider.OFFLINE_TIMEOUT_MS, d.state.nextDeadline(now))
    }

    @Test fun nextDeadline_firingAtItRingsBoardLost() {
        start(); advance(5_000)
        send(Event.Status(status()))
        now = d.state.nextDeadline(now)!!
        send(Event.Tick)
        assertEquals(Ring.BoardLost, ring)
        assertNull("nothing left to wait for once lost", d.state.nextDeadline(now))
    }

    @Test fun nextDeadline_whileDisconnected_isNothing() {
        start()
        send(Event.BrokerDisconnected)
        assertNull(d.state.nextDeadline(now))
    }

    // ---------- plain notifications ----------

    @Test fun phoneOfflineAllNight_staysSilent() {
        // v9: no internet on the phone → no notice, no ring, no "board lost" (we cannot know).
        start()
        send(Event.Status(status()))
        send(Event.BrokerDisconnected)
        advance(8 * 60 * 60_000)
        assertTrue(fx.none { it is Effect.Notify })
        assertNull(ring)
    }

    @Test fun phoneBackOnline_withActiveAlarm_ringsRightAway() {
        start(); advance(5_000)
        send(Event.BrokerDisconnected)
        advance(60 * 60_000)
        // Internet back: the board's retained active alarm arrives with the reconnect.
        send(Event.BrokerConnected)
        send(Event.Alarm(active("b9-1")))
        advance(AlarmDecider.SETTLE_MS)
        assertTrue(ring is Ring.Farm)
    }

    @Test fun battLowTransition_notifiesOnce() {
        start()
        send(Event.Status(status(battLow = true))) // first status ever: unknown before, no notice
        send(Event.Status(status(battLow = false)))
        send(Event.Status(status(battLow = true)))
        send(Event.Status(status(battLow = true)))
        assertEquals(1, notices<Notice.BattLow>().size)
    }

    @Test fun health() {
        start()
        assertEquals(Health.UNKNOWN, d.state.health())
        send(Event.Online(true)); send(Event.Status(status()))
        assertEquals(Health.OK, d.state.health())
        send(Event.Status(status(alarmId = "b1-1")))
        assertEquals(Health.FAULT, d.state.health())
        send(Event.Status(status())); send(Event.Online(false))
        assertEquals(Health.LOST, d.state.health())
        assertFalse(d.state.isFarmAlarmPending())
    }
}
