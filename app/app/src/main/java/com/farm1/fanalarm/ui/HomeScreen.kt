package com.farm1.fanalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.title
import com.farm1.fanalarm.monitor.SummaryKind
import com.farm1.fanalarm.monitor.summarize
import com.farm1.fanalarm.mqtt.ConnState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(snackbar: SnackbarHostState, onOpenSettings: () -> Unit, onOpenReadiness: () -> Unit) {
    val app = FarmApp.instance
    val d by app.monitor.decision.collectAsStateWithLifecycle()
    val conn by app.monitor.connection.collectAsStateWithLifecycle()
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val scope = rememberCoroutineScope()
    val readiness = rememberReadiness()

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("สถานะฟาร์ม", trailing = { ConnectionPill(conn) })

        // At most one "fix this" bar, most important first.
        when {
            settings?.isComplete == false ->
                AttentionBar("ยังไม่ได้ตั้งค่าการเชื่อมต่อ", "ไปหน้าตั้งค่า", onOpenSettings)
            readiness.failing > 0 ->
                AttentionBar("ยังตั้งค่าเครื่องไม่ครบ ${readiness.failing} ข้อ — การปลุกอาจไม่ทำงาน", "แก้ไขตอนนี้", onOpenReadiness)
        }

        RingBanner(d)
        StatusHero(d, conn, now)
        if (conn is ConnState.Waiting) ConnectionProblem(conn as ConnState.Waiting, now) { app.monitor.retryNow() }
        FarmDetails(d)

        // PROTOCOL 4.4 (v3): the board ignores `test` while a real FAN_STOP is active.
        val realAlarm = d.liveAlarm()?.isTest == false
        Panel(title = "ทดสอบระบบ") {
            Text(
                if (realAlarm) "ทดสอบไม่ได้ระหว่างที่พัดลมดับจริง"
                else "ส่งเสียงปลุกทดสอบไปมือถือทุกเครื่อง ลำโพงที่ฟาร์มจะไม่ดัง",
                style = MaterialTheme.typography.bodyMedium,
                color = FarmColors.TextSoft,
            )
            Spacer(Modifier.height(12.dp))
            BigOutlinedButton(
                "ทดสอบระบบ",
                enabled = !realAlarm,
                onClick = {
                    scope.launch {
                        val ok = app.monitor.sendTestCommand()
                        snackbar.showSnackbar(if (ok) "ส่งคำสั่งทดสอบแล้ว รอเสียงปลุกสักครู่" else "ส่งไม่สำเร็จ: แอพยังไม่ได้เชื่อมต่อ")
                    }
                },
            )
        }
    }
}

@Composable
private fun ConnectionPill(conn: ConnState) {
    val (color, text) = when (conn) {
        ConnState.Connected -> FarmColors.Ok to "เชื่อมต่อแล้ว"
        is ConnState.Connecting -> FarmColors.Lost to "กำลังเชื่อมต่อ"
        is ConnState.Waiting -> FarmColors.Fault to "ไม่ได้เชื่อมต่อ"
        ConnState.Idle -> FarmColors.Lost to "ยังไม่ตั้งค่า"
    }
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Text(text, style = MaterialTheme.typography.labelMedium, color = color, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Shown on the home screen too while ringing, in case the full-screen alarm was dismissed. */
@Composable
private fun RingBanner(d: DeciderState) {
    val ring = d.ring ?: return
    Surface(shape = MaterialTheme.shapes.large, color = FarmColors.Fault, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("กำลังเตือนอยู่", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(ring.title(), style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { FarmApp.instance.monitor.acknowledge(ring) },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FarmColors.Fault),
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) { Text("รับทราบ", style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun StatusHero(d: DeciderState, conn: ConnState, now: Long) {
    val summary = summarize(d, conn)
    val (color, icon) = heroLook(summary.kind)
    Surface(shape = MaterialTheme.shapes.large, color = color, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(8.dp))
            Text(summary.title, style = MaterialTheme.typography.displaySmall, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(
                d.statusAt?.let { "ข้อมูลล่าสุด ${clock(it)} (${agoText(now - it)})" } ?: "ยังไม่ได้รับข้อมูลจากบอร์ด",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            d.lastAck?.takeIf { it.alarmId == d.alarm?.id && d.alarm?.isActive == true }?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    "รับทราบแล้วโดย ${it.by} (${clock(it.ts * 1000)})",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun heroLook(kind: SummaryKind): Pair<Color, ImageVector> = when (kind) {
    SummaryKind.OK -> FarmColors.Ok to Icons.Filled.CheckCircle
    SummaryKind.FAULT -> FarmColors.Fault to Icons.Filled.Warning
    SummaryKind.LOST, SummaryKind.NOT_CONNECTED, SummaryKind.WAITING -> FarmColors.Lost to Icons.Filled.Info
}

@Composable
private fun ConnectionProblem(conn: ConnState.Waiting, now: Long, onRetry: () -> Unit) {
    Panel(title = "แอพเชื่อมต่อเซิร์ฟเวอร์ไม่ได้") {
        conn.error?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = FarmColors.Fault) }
        Text(
            "จะลองใหม่เองใน ${((conn.retryAt - now) / 1000).coerceAtLeast(0)} วินาที",
            style = MaterialTheme.typography.bodyMedium,
            color = FarmColors.TextSoft,
        )
        TextButton(onClick = onRetry) { Text("ลองเชื่อมต่อตอนนี้", style = MaterialTheme.typography.labelLarge) }
    }
}

/** Only what a farmer needs at a glance; technical details (firmware…) live in Settings. */
@Composable
private fun FarmDetails(d: DeciderState) {
    val s = d.status ?: return
    Panel(title = "ที่ฟาร์มตอนนี้") {
        InfoRow("พัดลม", if (s.fanFault) "ดับ" else "ทำงานปกติ", if (s.fanFault) Tone.BAD else Tone.GOOD)
        InfoRow("ลำโพงที่ฟาร์ม", if (s.sirenOn) "กำลังดัง" else "เงียบ", if (s.sirenOn) Tone.BAD else Tone.NORMAL)
        // Only knowable while the fan is down (PROTOCOL 4.1) — hide it otherwise instead of showing "—".
        if (s.switchOff) InfoRow("สวิตช์เสียงหน้าตู้", "ปิดอยู่!", Tone.BAD)
        InfoRow("ไฟบ้าน", if (s.powerLikelyOut) "น่าจะดับ" else "ปกติ", if (s.powerLikelyOut) Tone.BAD else Tone.GOOD)
        InfoRow(
            "แบตเตอรี่",
            (if (s.battLow) "อ่อน " else "ปกติ ") + (s.batt?.let { String.format(Locale.US, "(%.1f V)", it) } ?: ""),
            if (s.battLow) Tone.WARN else Tone.GOOD,
        )
        InfoRow(
            "สัญญาณ WiFi",
            s.rssi?.let { rssiText(it) } ?: "—",
            when {
                s.rssi == null -> Tone.NORMAL
                s.rssi!! < -80 -> Tone.WARN
                else -> Tone.GOOD
            },
            divider = false,
        )
    }
}

private fun rssiText(rssi: Int) = when {
    rssi >= -60 -> "ดีมาก"
    rssi >= -70 -> "ดี"
    rssi >= -80 -> "พอใช้"
    else -> "อ่อน"
}

fun agoText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s วินาทีก่อน"
        s < 3600 -> "${s / 60} นาทีก่อน"
        else -> "${s / 3600} ชม. ${(s % 3600) / 60} นาทีก่อน"
    }
}

fun clock(epochMs: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(epochMs))
