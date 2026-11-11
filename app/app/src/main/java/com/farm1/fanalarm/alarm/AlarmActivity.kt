package com.farm1.fanalarm.alarm

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.core.alarm.BoardLostPhase
import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.Ring
import com.farm1.fanalarm.core.alarm.details
import com.farm1.fanalarm.core.alarm.title
import com.farm1.fanalarm.ui.FarmColors
import com.farm1.fanalarm.ui.FarmTheme
import com.farm1.fanalarm.ui.clock

/** Shown over the lock screen by the full-screen intent. Big red, one big button. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { FarmTheme { AlarmScreen(onClose = ::finish) } }
    }
}

@Composable
private fun AlarmScreen(onClose: () -> Unit) {
    val monitor = FarmApp.instance.monitor
    val d by monitor.decision.collectAsStateWithLifecycle()
    // Remember what was ringing so that, once it stops, we can say why.
    var shown by remember { mutableStateOf(d.ring) }
    LaunchedEffect(d.ring) { d.ring?.let { shown = it } }

    val ring = d.ring
    if (ring != null) {
        Ringing(ring, d, onAck = { monitor.acknowledge(ring) })
    } else {
        Stopped(shown, d, onClose)
    }
}

@Composable
private fun Ringing(ring: Ring, d: DeciderState, onAck: () -> Unit) {
    val startedAt = when (ring) {
        is Ring.Farm -> ring.alarm.startedAt.takeIf { it > 0 }?.times(1000) ?: d.alarmAt
        Ring.BoardLost -> d.boardSeenAt
    }
    Column(
        Modifier.fillMaxSize().background(FarmColors.Fault).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(32.dp))
            Text(ring.title(), color = Color.White, fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            startedAt?.let {
                val label = if (ring == Ring.BoardLost) "ข้อมูลล่าสุดจากบอร์ด" else "เริ่มเมื่อ"
                Text("$label ${clock(it)}", color = Color.White, fontSize = 22.sp)
            }
            Spacer(Modifier.height(16.dp))
            ring.details().forEach { Text(it, color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center) }
        }
        Button(
            onClick = onAck,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FarmColors.Fault),
            modifier = Modifier.fillMaxWidth().height(120.dp),
        ) { Text("รับทราบ", fontSize = 40.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Stopped(shown: Ring?, d: DeciderState, onClose: () -> Unit) {
    val alarm = (shown as? Ring.Farm)?.alarm
    val ack = d.lastAck?.takeIf { alarm != null && it.alarmId == alarm.id }
    val reason = when {
        shown == null -> "ไม่มีการเตือนอยู่ตอนนี้"
        ack != null -> "รับทราบโดย ${ack.by}\nเวลา ${clock(ack.ts * 1000)}"
        alarm != null && d.alarm?.id == alarm.id && d.alarm?.isActive == false ->
            if (alarm.isTest) "ทดสอบระบบเสร็จ" else "พัดลมกลับมาทำงานแล้ว"
        alarm != null && alarm.id in d.staleIds -> "บอร์ดรีสตาร์ต เหตุเดิมสิ้นสุด"
        shown == Ring.BoardLost && d.boardLost == BoardLostPhase.NONE -> "บอร์ดกลับมาออนไลน์แล้ว"
        else -> "หยุดเตือนแล้ว"
    }
    Column(
        Modifier.fillMaxSize().background(FarmColors.Lost).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(32.dp))
            shown?.let { Text(it.title(), color = Color.White, fontSize = 24.sp, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(24.dp))
            Text(reason, color = Color.White, fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FarmColors.Lost),
            modifier = Modifier.fillMaxWidth().height(88.dp),
        ) { Text("ปิด", fontSize = 28.sp) }
    }
}
