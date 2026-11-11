package com.farm1.fanalarm.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolJsonTest {

    @Test fun parsesStatusFromProtocolExample_andIgnoresUnknownFields() {
        val s = ProtocolJson.parseStatus(
            """{"v":1,"ts":1762850000,"seq":1234,"fanFault":false,"sirenOn":false,"switchOff":false,
               "batt":13.62,"battLow":false,"powerLikelyOut":false,"alarmId":null,"rssi":-58,
               "uptime":86400,"fw":"1.0.0","somethingNew":{"x":1}}"""
        )!!
        assertEquals(1234, s.seq)
        assertEquals(13.62, s.batt!!, 0.001)
        assertNull(s.alarmId)
        assertEquals(-58, s.rssi)
    }

    @Test fun parsesAlarm() {
        val a = ProtocolJson.parseAlarm(
            """{"v":1,"id":"b17-3","type":"FAN_STOP","state":"active","startedAt":1762850000,
               "clearedAt":null,"sirenOn":true,"switchOff":false,"powerLikelyOut":false,"batt":12.71}"""
        )!!
        assertEquals("b17-3", a.id)
        assertTrue(a.isActive)
        assertFalse(a.isTest)
    }

    @Test fun garbageReturnsNull() {
        assertNull(ProtocolJson.parseStatus("not json"))
        assertNull(ProtocolJson.parseAlarm("""{"v":1}""")) // missing id/state
        assertNull(ProtocolJson.parseAck(""))
    }

    @Test fun online() {
        assertEquals(true, ProtocolJson.parseOnline("online"))
        assertEquals(false, ProtocolJson.parseOnline(" offline\n"))
        assertNull(ProtocolJson.parseOnline("{}"))
    }

    @Test fun encodesAckAndCmdWithVersion() {
        val ack = ProtocolJson.encode(AckMsg(alarmId = "b17-3", by = "มือถือพ่อ", ts = 1762850030))
        assertEquals("""{"v":1,"alarmId":"b17-3","by":"มือถือพ่อ","ts":1762850030}""", ack)
        assertEquals("""{"v":1,"cmd":"test"}""", ProtocolJson.encode(CmdMsg(cmd = CmdMsg.TEST)))
    }
}
