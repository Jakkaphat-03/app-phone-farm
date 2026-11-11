package com.farm1.fanalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.farm1.fanalarm.BuildConfig
import com.farm1.fanalarm.FarmApp
import com.farm1.fanalarm.data.FarmSettings
import com.farm1.fanalarm.data.normalizeHost
import com.farm1.fanalarm.monitor.FarmMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(snackbar: SnackbarHostState) {
    val app = FarmApp.instance
    val scope = rememberCoroutineScope()
    val d by app.monitor.decision.collectAsStateWithLifecycle()

    var loaded by rememberSaveable { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(FarmSettings.DEFAULT_PORT.toString()) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var testing by rememberSaveable { mutableStateOf(false) }
    var testOk by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var testMessage by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        val s = app.settings.settings.first()
        host = s.host
        port = s.port.toString()
        username = s.username
        password = s.password
        deviceName = s.deviceName
        loaded = true
    }

    fun validate(): String? = when {
        normalizeHost(host).isEmpty() -> "กรุณากรอกที่อยู่เซิร์ฟเวอร์ (Host)"
        port.toIntOrNull()?.takeIf { it in 1..65535 } == null -> "Port ไม่ถูกต้อง"
        username.isBlank() -> "กรุณากรอกชื่อผู้ใช้"
        password.isEmpty() -> "กรุณากรอกรหัสผ่าน"
        deviceName.isBlank() -> "กรุณาตั้งชื่อเครื่องนี้"
        else -> null
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("ตั้งค่า")

        Panel(title = "ชื่อเครื่องนี้") {
            Text(
                "จะแสดงให้มือถือเครื่องอื่นเห็นเวลากดรับทราบ เช่น \"รับทราบแล้วโดย มือถือพ่อ\"",
                style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft,
            )
            Field(deviceName, { deviceName = it }, "ชื่อเครื่อง", placeholder = "เช่น มือถือพ่อ")
        }

        Panel(title = "เซิร์ฟเวอร์ (EMQX Cloud)") {
            Text(
                "ปกติตั้งครั้งเดียว ไม่ต้องแก้อีก",
                style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft,
            )
            Field(host, { host = it }, "ที่อยู่เซิร์ฟเวอร์ (Host)", keyboard = KeyboardType.Uri)
            Field(port, { port = it.filter(Char::isDigit) }, "Port", keyboard = KeyboardType.Number)
            Field(username, { username = it.trim() }, "ชื่อผู้ใช้ (Username)")
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("รหัสผ่าน (Password)") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "ซ่อน" else "แสดง") }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text(
                "รหัสผ่านถูกเข้ารหัสเก็บไว้ในเครื่องนี้เท่านั้น",
                style = MaterialTheme.typography.bodySmall, color = FarmColors.TextSoft,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        BigButton("บันทึก", onClick = {
            val err = validate()
            if (err != null) {
                scope.launch { snackbar.showSnackbar(err) }
                return@BigButton
            }
            host = normalizeHost(host)
            scope.launch {
                app.settings.save(host, port.toInt(), username, password, deviceName.trim())
                snackbar.showSnackbar("บันทึกแล้ว กำลังเชื่อมต่อใหม่")
            }
        })
        BigOutlinedButton(
            if (testing) "กำลังทดสอบ…" else "ทดสอบการเชื่อมต่อ",
            enabled = !testing,
            onClick = {
                val err = validate()
                if (err != null) {
                    testOk = false
                    testMessage = err
                    return@BigOutlinedButton
                }
                testing = true
                testOk = null
                scope.launch {
                    val clientId = app.settings.settings.first().clientId
                    val s = FarmSettings(normalizeHost(host), port.toInt(), username, password, deviceName, clientId)
                    val error = FarmMonitor.testConnection(s)
                    testOk = error == null
                    testMessage = error ?: "เชื่อมต่อสำเร็จ อย่าลืมกด \"บันทึก\""
                    testing = false
                }
            },
        )
        testOk?.let { ok ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = (if (ok) FarmColors.Ok else FarmColors.Fault).copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    (if (ok) "✅ " else "❌ ") + testMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (ok) FarmColors.Ok else FarmColors.Fault,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        Panel(title = "ข้อมูลระบบ") {
            InfoRow("เวอร์ชันแอพ", BuildConfig.VERSION_NAME)
            InfoRow("เฟิร์มแวร์บอร์ด", d.status?.fw ?: "—")
            InfoRow(
                "สัญญาณ WiFi ที่ฟาร์ม",
                d.status?.rssi?.let { "$it dBm" } ?: "—",
                divider = false,
            )
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
