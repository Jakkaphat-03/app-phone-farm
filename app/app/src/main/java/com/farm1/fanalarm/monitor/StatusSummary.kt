package com.farm1.fanalarm.monitor

import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.Health
import com.farm1.fanalarm.mqtt.ConnState

enum class SummaryKind { OK, FAULT, LOST, NOT_CONNECTED, WAITING }

data class StatusSummary(val kind: SummaryKind, val title: String)

/** One headline for the home card and the persistent notification, so both always agree. */
fun summarize(d: DeciderState, conn: ConnState): StatusSummary {
    val health = d.health()
    return when {
        health == Health.FAULT -> StatusSummary(SummaryKind.FAULT, "พัดลมดับ")
        health == Health.LOST -> StatusSummary(SummaryKind.LOST, "ขาดการติดต่อ")
        conn == ConnState.Idle -> StatusSummary(SummaryKind.NOT_CONNECTED, "ยังไม่ได้ตั้งค่าการเชื่อมต่อ")
        conn != ConnState.Connected -> StatusSummary(SummaryKind.NOT_CONNECTED, "แอพไม่ได้เชื่อมต่อ")
        health == Health.UNKNOWN -> StatusSummary(SummaryKind.WAITING, "รอข้อมูลจากบอร์ด")
        else -> StatusSummary(SummaryKind.OK, "ปกติ")
    }
}
