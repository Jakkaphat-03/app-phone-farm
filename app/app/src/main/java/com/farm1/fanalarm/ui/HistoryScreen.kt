package com.farm1.fanalarm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.data.EventEntity
import com.farm1.fanalarm.data.EventKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen() {
    val events by FarmApp.instance.history.recent.collectAsStateWithLifecycle(initialValue = null)
    val list = events ?: return

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ScreenHeader("ประวัติ", "เก็บย้อนหลัง 90 วัน") }
        if (list.isEmpty()) {
            item {
                Panel { Text("ยังไม่มีเหตุการณ์", style = MaterialTheme.typography.bodyLarge, color = FarmColors.TextSoft) }
            }
        }
        var lastDay: String? = null
        list.forEach { e ->
            val day = dayText(e.at)
            if (day != lastDay) {
                lastDay = day
                item(key = "day-${e.id}") {
                    Text(day, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
                }
            }
            item(key = e.id) { EventRow(e) }
        }
    }
}

@Composable
private fun EventRow(e: EventEntity) {
    val important = e.kind == EventKind.ALARM_STARTED || e.kind == EventKind.BOARD_LOST
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = FarmColors.Surface,
        border = BorderStroke(1.dp, if (important) FarmColors.Fault.copy(alpha = 0.4f) else FarmColors.Line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Text(clock(e.at), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
            Box(Modifier.padding(top = 9.dp, end = 12.dp).size(12.dp).background(colorOf(e.kind), CircleShape))
            Column {
                Text(
                    e.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (important) FontWeight.Bold else FontWeight.Normal,
                    color = if (important) FarmColors.Fault else FarmColors.Text,
                )
                e.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft) }
            }
        }
    }
}

private fun colorOf(k: EventKind): Color = when (k) {
    EventKind.ALARM_STARTED, EventKind.BOARD_LOST -> FarmColors.Fault
    EventKind.BATT_LOW -> FarmColors.Warn
    EventKind.CLEARED, EventKind.BOARD_BACK, EventKind.STALE_ENDED -> FarmColors.Ok
    EventKind.ACKED, EventKind.TEST_STARTED -> FarmColors.Lost
}

private fun dayText(ms: Long): String =
    SimpleDateFormat("EEEE d MMMM yyyy", Locale.forLanguageTag("th-TH")).format(Date(ms))
