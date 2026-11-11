package com.farm1.fanalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.readiness.COLOR_OS_STEPS
import com.farm1.fanalarm.readiness.Check
import com.farm1.fanalarm.readiness.Readiness
import kotlinx.coroutines.launch

data class ReadinessState(val checks: List<Check>, val manualDone: Set<String>) {
    /** Manual ColorOS steps only count on ColorOS phones. */
    val manualPending: Int get() = if (Readiness.isColorOs) COLOR_OS_STEPS.count { it.id !in manualDone } else 0
    val failing: Int get() = checks.count { !it.ok } + manualPending
}

/** Re-checks every time the screen comes back (e.g. returning from a system settings page). */
@Composable
fun rememberReadiness(): ReadinessState {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val checks = remember(version) { Readiness.check(context) }
    val manual by FarmApp.instance.settings.manualStepsDone.collectAsStateWithLifecycle(initialValue = emptySet())
    return ReadinessState(checks, manual)
}

@Composable
fun ReadinessScreen(snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberReadiness()
    // Unfinished items first, so what needs doing is always at the top.
    val checks = state.checks.sortedBy { it.ok }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("ความพร้อมของเครื่อง", "ต้องครบทุกข้อ มือถือถึงจะปลุกได้แน่นอน")
        Summary(state.failing)

        checks.forEach { c -> CheckCard(c) {
            if (!Readiness.fix(context, c.id)) {
                scope.launch { snackbar.showSnackbar("เปิดหน้านี้ไม่ได้ จะเปิดหน้าข้อมูลแอพแทน") }
                Readiness.openAppInfo(context)
            }
        } }

        Spacer(Modifier.height(4.dp))
        Text("สำหรับมือถือ Oppo (ColorOS)", style = MaterialTheme.typography.titleMedium)
        Text(
            if (Readiness.isColorOs) "ข้อเหล่านี้แอพตรวจเองไม่ได้ ทำตามทีละข้อ แล้วติ๊ก \"ทำแล้ว\""
            else "เครื่องนี้ไม่ใช่ Oppo ข้ามส่วนนี้ได้",
            style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft,
        )
        BigOutlinedButton("เปิดหน้าเริ่มทำงานอัตโนมัติ", onClick = { Readiness.openAutoStart(context) })
        BigOutlinedButton("เปิดหน้าข้อมูลแอพ", onClick = { Readiness.openAppInfo(context) })

        COLOR_OS_STEPS.forEachIndexed { i, step ->
            val done = step.id in state.manualDone
            Panel {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${step.title}", style = MaterialTheme.typography.titleSmall)
                        Text(step.how, style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Checkbox(checked = done, onCheckedChange = { v ->
                            scope.launch { FarmApp.instance.settings.setManualStepDone(step.id, v) }
                        })
                        Text("ทำแล้ว", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(failing: Int) {
    val ok = failing == 0
    val color = if (ok) FarmColors.Ok else FarmColors.Warn
    Surface(shape = MaterialTheme.shapes.large, color = color, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp),
            )
            Text(
                if (ok) "พร้อมใช้งานครบทุกข้อ" else "ยังต้องแก้อีก $failing ข้อ",
                style = MaterialTheme.typography.titleLarge, color = Color.White,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
    }
}

@Composable
private fun CheckCard(c: Check, onFix: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (c.ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = if (c.ok) "เรียบร้อย" else "ยังไม่เรียบร้อย",
                tint = if (c.ok) FarmColors.Ok else FarmColors.Warn,
                modifier = Modifier.size(32.dp),
            )
            Text(
                c.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (c.ok) FontWeight.Normal else FontWeight.SemiBold,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (!c.ok) {
            Text(c.why, style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
            c.actionLabel?.let { BigButton(it, onClick = onFix, color = FarmColors.Warn) }
        }
    }
}
