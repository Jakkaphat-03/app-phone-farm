package com.farm1.fanalarm.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.farm1.fanalarm.service.MonitorService
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Opening the app is the moment Android always allows starting a foreground service.
        MonitorService.start(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { FarmTheme { MainScreen() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("หน้าแรก", Icons.Filled.Home),
    HISTORY("ประวัติ", Icons.AutoMirrored.Filled.List),
    SETTINGS("ตั้งค่า", Icons.Filled.Settings),
    READINESS("ความพร้อม", Icons.Filled.CheckCircle),
}

@Composable
private fun MainScreen() {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val snackbar = remember { SnackbarHostState() }
    val failing = rememberReadiness().failing
    Scaffold(
        containerColor = FarmColors.Background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = FarmColors.Surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            if (t == Tab.READINESS && failing > 0) {
                                BadgedBox(badge = { Badge(containerColor = FarmColors.Warn) { Text("$failing") } }) {
                                    Icon(t.icon, contentDescription = null, modifier = Modifier.size(28.dp))
                                }
                            } else {
                                Icon(t.icon, contentDescription = null, modifier = Modifier.size(28.dp))
                            }
                        },
                        label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.HOME -> HomeScreen(snackbar, onOpenSettings = { tab = Tab.SETTINGS }, onOpenReadiness = { tab = Tab.READINESS })
                Tab.SETTINGS -> SettingsScreen(snackbar)
                Tab.HISTORY -> HistoryScreen()
                Tab.READINESS -> ReadinessScreen(snackbar)
            }
        }
    }
}

