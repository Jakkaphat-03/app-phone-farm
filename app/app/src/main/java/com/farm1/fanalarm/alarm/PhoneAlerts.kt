package com.farm1.fanalarm.alarm

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.farm1.fanalarm.R
import com.farm1.fanalarm.core.alarm.AlarmDecider
import com.farm1.fanalarm.core.alarm.DeciderState
import com.farm1.fanalarm.core.alarm.Notice
import com.farm1.fanalarm.core.alarm.Ring
import com.farm1.fanalarm.core.alarm.details
import com.farm1.fanalarm.core.alarm.title
import com.farm1.fanalarm.monitor.Alerts
import com.farm1.fanalarm.service.Channels
import com.farm1.fanalarm.ui.MainActivity
import com.farm1.fanalarm.ui.clock
import java.util.Locale

/**
 * Turns decider effects into what the user hears and sees:
 * full-screen notification (→ AlarmActivity) + siren while ringing, plain notifications for notices.
 */
class PhoneAlerts(private val context: Context) : Alerts {

    private val player = AlarmPlayer(context)
    private val nm = NotificationManagerCompat.from(context)

    @Synchronized
    override fun setRing(ring: Ring?, state: DeciderState) {
        if (ring == null) {
            player.stop()
            nm.cancel(ALARM_NOTIFICATION_ID)
            return
        }
        // Sound first: even if the notification is blocked, the phone must still be loud.
        player.start()
        post(ALARM_NOTIFICATION_ID, alarmNotification(ring))
    }

    override fun notify(notice: Notice) {
        val (id, title, text) = when (notice) {
            is Notice.AckedBy -> Triple(101, "หยุดเตือนแล้ว", "รับทราบโดย ${notice.by} เวลา ${clock(notice.ts * 1000)}")
            is Notice.Cleared ->
                if (notice.alarm.isTest) Triple(102, "ทดสอบระบบเสร็จ", "ระบบเตือนทำงานปกติ")
                else Triple(102, "พัดลมกลับมาทำงานแล้ว", "เหตุพัดลมดับสิ้นสุดแล้ว")
            is Notice.StaleEnded -> Triple(103, "บอร์ดรีสตาร์ต เหตุเดิมสิ้นสุด", "บอร์ดไม่ได้รายงานเหตุนี้แล้ว")
            Notice.BoardBack -> Triple(104, "บอร์ดกลับมาออนไลน์", "ได้รับข้อมูลจากฟาร์มอีกครั้ง")
            is Notice.BattLow -> Triple(
                105, "แบตที่ฟาร์มอ่อน",
                notice.batt?.let { String.format(Locale.US, "แรงดันแบต %.2f V", it) } ?: "เช็คแบตและเครื่องชาร์จ",
            )
            Notice.BrokerLost -> Triple(
                106, "แอพขาดการเชื่อมต่อ",
                "ต่อเซิร์ฟเวอร์ไม่ได้เกิน ${AlarmDecider.BROKER_LOST_MS / 60_000} นาที — เช็คอินเทอร์เน็ตของมือถือ",
            )
        }
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        post(
            id,
            NotificationCompat.Builder(context, Channels.INFO)
                .setSmallIcon(R.drawable.ic_stat_fan)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun alarmNotification(ring: Ring): android.app.Notification {
        val fullScreen = PendingIntent.getActivity(
            context, 10,
            Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ack = PendingIntent.getBroadcast(
            context, 11,
            Intent(context, AckReceiver::class.java)
                .putExtra(AckReceiver.EXTRA_ALARM_ID, (ring as? Ring.Farm)?.alarm?.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, Channels.alarmChannelId(context))
            .setSmallIcon(R.drawable.ic_stat_fan)
            .setContentTitle(ring.title())
            .setContentText(ring.details().joinToString(" · "))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(0xFFC62828.toInt())
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .addAction(0, "รับทราบ", ack)
            .build()
    }

    @SuppressLint("MissingPermission") // checked by areNotificationsEnabled; readiness screen asks for it
    private fun post(id: Int, n: android.app.Notification) {
        if (!nm.areNotificationsEnabled()) return
        try {
            nm.notify(id, n)
        } catch (e: SecurityException) {
            // Permission revoked between the check and the call — sound still plays.
        }
    }

    companion object {
        const val ALARM_NOTIFICATION_ID = 2
    }
}
