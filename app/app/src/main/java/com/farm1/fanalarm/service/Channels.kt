package com.farm1.fanalarm.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object Channels {
    /** Persistent "ปกติ · อัปเดต 16:40" notification of the foreground service. Silent. */
    const val STATUS = "status"

    /** Plain notices: fan back, acked by, board back, battery low… */
    const val INFO = "info"

    /**
     * Full-screen alarm. Sound and vibration come from AlarmPlayer (alarm stream), not from the channel.
     * An app may only turn on "bypass Do Not Disturb" when it creates a channel while it holds DND access,
     * and cannot change it afterwards — so there is a second channel id used once access is granted.
     */
    private const val ALARM = "alarm"
    private const val ALARM_DND = "alarm_dnd"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(STATUS, "สถานะการเฝ้าระวัง", NotificationManager.IMPORTANCE_LOW).apply {
                description = "แสดงสถานะล่าสุดตลอดเวลา (ไม่มีเสียง)"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(INFO, "แจ้งเตือนทั่วไป", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "พัดลมกลับมาทำงาน, มีคนรับทราบแล้ว, บอร์ดกลับมาออนไลน์, แบตอ่อน"
            }
        )
        alarmChannelId(context)
    }

    fun alarmChannelId(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java)
        val dnd = nm.isNotificationPolicyAccessGranted
        val id = if (dnd) ALARM_DND else ALARM
        if (nm.getNotificationChannel(id) == null) {
            nm.createNotificationChannel(
                NotificationChannel(id, "ปลุกเมื่อพัดลมดับ", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "ปลุกเต็มจอ เสียงดังผ่านช่องนาฬิกาปลุก"
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(dnd)
                }
            )
        }
        return id
    }
}
