package com.farm1.fanalarm.core.alarm

import java.util.Locale

/** Thai headline for the alarm screen. */
fun Ring.title(): String = when (this) {
    Ring.BoardLost -> "บอร์ดขาดการติดต่อ"
    is Ring.Farm -> when {
        alarm.isTest -> "ทดสอบระบบ"
        // A silent siren at the farm is the most urgent detail: nobody there is hearing it.
        alarm.switchOff -> "พัดลมดับ — สวิตช์เสียงที่ฟาร์มปิดอยู่"
        alarm.powerLikelyOut -> "พัดลมดับ — น่าจะไฟบ้านดับ"
        else -> "พัดลมดับ!"
    }
}

/** Short detail lines under the headline. */
fun Ring.details(): List<String> = when (this) {
    Ring.BoardLost -> listOf("ไม่ได้รับข้อมูลจากบอร์ด", "เช็คไฟและอินเทอร์เน็ตที่ฟาร์ม")
    is Ring.Farm -> buildList {
        if (alarm.isTest) {
            add("นี่คือการทดสอบ ลำโพงที่ฟาร์มไม่ได้ดัง")
        } else {
            add(if (alarm.sirenOn) "ลำโพงที่ฟาร์มกำลังดัง" else "ลำโพงที่ฟาร์มไม่ดัง")
            if (alarm.switchOff) add("สวิตช์เสียงหน้าตู้ปิดอยู่")
            if (alarm.powerLikelyOut) add("น่าจะไฟบ้านดับ")
        }
        alarm.batt?.let { add(String.format(Locale.US, "แบต %.2f V", it)) }
    }
}
