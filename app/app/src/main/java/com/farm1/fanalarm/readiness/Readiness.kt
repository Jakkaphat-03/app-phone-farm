package com.farm1.fanalarm.readiness

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.farm1.fanalarm.service.Channels

/** One automatic check on the "ตรวจความพร้อม" screen. */
data class Check(
    val id: String,
    val title: String,
    val why: String,
    val ok: Boolean,
    val actionLabel: String?,
)

object Readiness {

    /** ColorOS family (Oppo / realme / OnePlus on ColorOS-based OxygenOS). */
    val isColorOs: Boolean
        get() = Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus")

    fun check(context: Context): List<Check> {
        val nm = context.getSystemService(NotificationManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val am = context.getSystemService(AlarmManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val alarmChannel = nm.getNotificationChannel(Channels.alarmChannelId(context))

        return buildList {
            add(
                Check(
                    "notifications", "อนุญาตการแจ้งเตือน",
                    "ไม่อนุญาต = ปลุกเต็มจอไม่ได้ และไม่เห็นสถานะ",
                    NotificationManagerCompat.from(context).areNotificationsEnabled(),
                    "เปิดการแจ้งเตือน",
                )
            )
            add(
                Check(
                    "alarm_channel", "ช่องแจ้งเตือน \"ปลุกเมื่อพัดลมดับ\" เปิดอยู่",
                    "ถ้าถูกปิดหรือลดระดับ การปลุกจะไม่เด้ง",
                    alarmChannel != null && alarmChannel.importance >= NotificationManager.IMPORTANCE_HIGH,
                    "ตั้งค่าช่องนี้",
                )
            )
            add(
                Check(
                    "full_screen", "อนุญาตแจ้งเตือนเต็มจอ",
                    "ให้หน้าปลุกสีแดงขึ้นทับจอล็อกได้",
                    if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true,
                    "อนุญาตเต็มจอ",
                )
            )
            add(
                Check(
                    "battery", "ยกเว้นการประหยัดแบต",
                    "ไม่ยกเว้น = ระบบอาจปิดแอพหรือหน่วงการตื่นเช็คทุกนาที",
                    pm.isIgnoringBatteryOptimizations(context.packageName),
                    "ยกเว้นแอพนี้",
                )
            )
            add(
                Check(
                    "background_data", "ใช้เน็ตได้ตอนอยู่เบื้องหลัง",
                    "ถ้าโหมดประหยัดข้อมูลบล็อกแอพนี้ แอพจะไม่ได้รับการเตือนตอนปิดหน้าจอ (ไม่ได้บังคับเปิดเน็ต)",
                    context.getSystemService(ConnectivityManager::class.java).restrictBackgroundStatus !=
                        ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
                    "อนุญาต",
                )
            )
            add(
                Check(
                    "dnd", "สิทธิ์ทะลุโหมดห้ามรบกวน",
                    "ให้การปลุกขึ้นได้แม้เปิดโหมดห้ามรบกวน",
                    nm.isNotificationPolicyAccessGranted,
                    "ให้สิทธิ์",
                )
            )
            add(
                Check(
                    "alarm_volume", "เสียงช่องนาฬิกาปลุกไม่ได้ปิด",
                    "แอพจะดันเสียงเป็นสูงสุดตอนปลุกอยู่แล้ว แต่ไม่ควรปิดไว้",
                    audio.getStreamVolume(AudioManager.STREAM_ALARM) > 0,
                    "ตั้งเป็นสูงสุด",
                )
            )
            if (Build.VERSION.SDK_INT >= 31) {
                add(
                    Check(
                        "exact_alarm", "อนุญาตตั้งนาฬิกาปลุก",
                        "ใช้ปลุกเครื่องมาเช็คทุกนาทีตอนจอดับ",
                        am.canScheduleExactAlarms(),
                        "อนุญาต",
                    )
                )
            }
        }
    }

    /** Opens the screen that fixes [checkId]. Returns false if nothing could be opened. */
    fun fix(context: Context, checkId: String): Boolean {
        val pkg = context.packageName
        val pkgUri = Uri.parse("package:$pkg")
        return when (checkId) {
            "notifications" -> open(
                context,
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
            )
            "alarm_channel" -> open(
                context,
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, Channels.alarmChannelId(context)),
            )
            "full_screen" -> Build.VERSION.SDK_INT >= 34 &&
                open(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkgUri))
            "battery" -> open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)) ||
                open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            "background_data" ->
                open(context, Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, pkgUri)) ||
                    openAppInfo(context)
            "dnd" -> open(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            "alarm_volume" -> {
                val audio = context.getSystemService(AudioManager::class.java)
                runCatching {
                    audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), AudioManager.FLAG_SHOW_UI)
                }.isSuccess
            }
            "exact_alarm" -> Build.VERSION.SDK_INT >= 31 &&
                open(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri))
            else -> false
        }
    }

    /**
     * ColorOS "auto-start" manager. The component moved between ColorOS versions, so try the known
     * ones and fall back to the standard App info page.
     */
    fun openAutoStart(context: Context): Boolean {
        val candidates = listOf(
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        )
        return candidates.any { open(context, Intent().setComponent(it)) } || openAppInfo(context)
    }

    fun openAppInfo(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))

    private fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false // OEM screen exists but is not exported to us
    }
}

/** Steps that cannot be checked automatically. The user ticks them off; stored in settings. */
data class ManualStep(val id: String, val title: String, val how: String)

val COLOR_OS_STEPS = listOf(
    ManualStep(
        "autostart", "อนุญาตให้เริ่มทำงานอัตโนมัติ",
        "ตั้งค่า → แอพ → การจัดการแอพ → เตือนพัดลมดับ → เปิด \"อนุญาตให้เริ่มทำงานอัตโนมัติ\" (บางรุ่นอยู่ใน แอพ → เริ่มอัตโนมัติ)",
    ),
    ManualStep(
        "background", "อนุญาตกิจกรรมเบื้องหลัง",
        "หน้าข้อมูลแอพ → การใช้แบตเตอรี่ → เปิด \"อนุญาตกิจกรรมเบื้องหลัง\" (Allow background activity)",
    ),
    ManualStep(
        "background_data", "อนุญาตข้อมูลเบื้องหลัง",
        "หน้าข้อมูลแอพ → การใช้ข้อมูล (Data usage) → เปิด \"ข้อมูลเบื้องหลัง\" ทั้ง WiFi และข้อมูลมือถือ — ColorOS อาจตัดเน็ตแอพตอนปิดจอถ้าไม่เปิดข้อนี้",
    ),
    ManualStep(
        "battery_unrestricted", "ตั้งการใช้แบตเป็น \"ไม่จำกัด\"",
        "หน้าข้อมูลแอพ → การใช้แบตเตอรี่ → เลือก \"ไม่จำกัด\" (Unrestricted) — ถ้ามี \"ปรับให้เหมาะสม/ประหยัดอัจฉริยะ\" ให้ปิด",
    ),
    ManualStep(
        "lock_recents", "ล็อกแอพในหน้าแอพล่าสุด",
        "เปิดหน้าแอพล่าสุด (ปัดขึ้นค้าง) → กดค้างหรือแตะ ⋮ บนการ์ดแอพนี้ → \"ล็อก\" (จะมีรูปกุญแจ) กันไม่ให้ถูกปิดเวลากด \"ล้างทั้งหมด\"",
    ),
)
