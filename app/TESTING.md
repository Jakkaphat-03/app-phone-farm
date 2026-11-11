# ทดสอบแอพด้วย MQTT Explorer (บอร์ดปลอม)

ใช้ MQTT Explorer บนคอมทำตัวเป็นบอร์ด ESP32 ส่งข้อความไปที่ EMQX Cloud แล้วดูผลบนมือถือ (หรือมือถือจำลอง)
อ้างอิงรูปแบบข้อความจาก `../PROTOCOL.md` (v2)

## 1. ตั้งค่า MQTT Explorer

| ช่อง | ค่า |
|---|---|
| Protocol | `mqtt://` |
| Host | Address จากหน้า Deployment Overview ของ EMQX Cloud |
| Port | `8883` |
| Encryption (tls) | **เปิด** |
| Validate certificate | เปิด |
| Username / Password | ของผู้ใช้ `esp32-farm` (ทำตัวเป็นบอร์ด) |
| ADVANCED → Client ID | `esp32-farm-01` (หรืออะไรก็ได้ที่ไม่ซ้ำ) |

ADVANCED → subscribe `farm1/#` เพื่อจะเห็นข้อความที่แอพส่ง (ack, cmd) ด้วย

วิธีส่ง: ด้านขวาช่อง **Publish** → ใส่ topic → เลือกรูปแบบ (`json` หรือ `raw`) → วาง payload → ติ๊ก **retain** ตามตาราง → QoS 1 → กด PUBLISH

> **ระวัง:** บอร์ดจริงส่ง `status` ทุก 30 วินาที แต่ MQTT Explorer ส่งครั้งเดียว — ถ้าไม่กดส่ง status ซ้ำภายใน **2 นาที** แอพจะเตือน "บอร์ดขาดการติดต่อ" (ซึ่งถูกต้องตาม PROTOCOL) ระหว่างทดสอบเรื่องอื่นให้กดส่ง status ซ้ำเรื่อยๆ
>
> `ts` / `startedAt` ใส่ `0` ได้ — แอพจะใช้เวลาที่ได้รับข้อความแทน

## 2. ล้างของค้าง (ทำก่อนเริ่มแต่ละรอบ)

ข้อความ retained จะค้างบน broker ตลอด ถ้าอยากเริ่มใหม่สะอาดๆ: ใน MQTT Explorer คลิกที่ topic `farm1` ในต้นไม้ทางซ้าย → กดไอคอนถังขยะ (Delete retained topics) หรือ publish payload ว่าง + retain ไปที่แต่ละ topic

## 3. Payload สำเร็จรูป

ทุกกรณี: QoS 1 · ถ้าต้องส่งหลายข้อความ ให้ส่ง **ตามลำดับที่เขียน** (alarm ก่อน status ตาม PROTOCOL 5.4)

### A. ปกติ
1. `farm1/device/online` · raw · **retain ✅**
```
online
```
2. `farm1/device/status` · json · **retain ✅**
```json
{"v":1,"ts":0,"seq":1,"fanFault":false,"sirenOn":false,"switchOff":false,"batt":13.62,"battLow":false,"powerLikelyOut":false,"alarmId":null,"rssi":-58,"uptime":3600,"fw":"1.0.0"}
```
**ควรเห็น:** การ์ดเขียว "ปกติ", รายละเอียดครบ, "อัปเดต x วินาทีก่อน" นับขึ้นเรื่อยๆ

### B. พัดลมดับ
1. `farm1/device/alarm` · json · **retain ✅**
```json
{"v":1,"id":"b1-1","type":"FAN_STOP","state":"active","startedAt":0,"clearedAt":null,"sirenOn":true,"switchOff":false,"powerLikelyOut":false,"batt":12.71}
```
2. `farm1/device/status` · json · **retain ✅**
```json
{"v":1,"ts":0,"seq":2,"fanFault":true,"sirenOn":true,"switchOff":false,"batt":12.71,"battLow":false,"powerLikelyOut":false,"alarmId":"b1-1","rssi":-58,"uptime":3700,"fw":"1.0.0"}
```
**ควรเห็น:** การ์ดแดง "พัดลมดับ" + ปลุก "พัดลมดับ!" · กด "รับทราบ" → เห็นข้อความใน `farm1/alarm/ack` ที่ MQTT Explorer (retained) และการ์ดขึ้น "รับทราบโดย …"

### C. พัดลมดับ + สวิตช์เสียงหน้าตู้ปิด
(ใช้ id ใหม่ ถ้า B ถูกรับทราบไปแล้ว)
1. `farm1/device/alarm` · json · **retain ✅**
```json
{"v":1,"id":"b1-2","type":"FAN_STOP","state":"active","startedAt":0,"clearedAt":null,"sirenOn":false,"switchOff":true,"powerLikelyOut":false,"batt":12.70}
```
2. `farm1/device/status` · json · **retain ✅**
```json
{"v":1,"ts":0,"seq":3,"fanFault":true,"sirenOn":false,"switchOff":true,"batt":12.70,"battLow":false,"powerLikelyOut":false,"alarmId":"b1-2","rssi":-58,"uptime":3800,"fw":"1.0.0"}
```
**ควรเห็น:** ปลุก "พัดลมดับ — สวิตช์เสียงที่ฟาร์มปิดอยู่", รายละเอียด "สวิตช์เสียงหน้าตู้: ปิดอยู่!"

### D. พัดลมดับ + น่าจะไฟบ้านดับ
1. `farm1/device/alarm` · json · **retain ✅**
```json
{"v":1,"id":"b1-3","type":"FAN_STOP","state":"active","startedAt":0,"clearedAt":null,"sirenOn":true,"switchOff":false,"powerLikelyOut":true,"batt":12.40}
```
2. `farm1/device/status` · json · **retain ✅**
```json
{"v":1,"ts":0,"seq":4,"fanFault":true,"sirenOn":true,"switchOff":false,"batt":12.40,"battLow":false,"powerLikelyOut":true,"alarmId":"b1-3","rssi":-58,"uptime":3900,"fw":"1.0.0"}
```
**ควรเห็น:** ปลุก "พัดลมดับ — น่าจะไฟบ้านดับ", รายละเอียด "ไฟบ้าน: น่าจะดับ"

### E. พัดลมกลับมา (cleared)
ใช้ id เดียวกับ alarm ที่ active อยู่ (ตัวอย่างนี้ `b1-3`)
1. `farm1/device/alarm` · json · **retain ✅**
```json
{"v":1,"id":"b1-3","type":"FAN_STOP","state":"cleared","startedAt":0,"clearedAt":0,"sirenOn":false,"switchOff":false,"powerLikelyOut":false,"batt":13.50}
```
2. `farm1/device/status` → ส่ง payload ของกรณี **A** (retain ✅)

**ควรเห็น:** หยุดปลุก, การ์ดกลับเป็นเขียว, แจ้งเตือนธรรมดา "พัดลมกลับมาทำงานแล้ว" (แจ้งเตือนมาในขั้น 4)

### F. แบตอ่อน
ต้องส่งแบบปกติ (กรณี A) ก่อน 1 ครั้ง แล้วค่อยส่งอันนี้ — แอพแจ้งเฉพาะตอน "เปลี่ยน" จากปกติเป็นอ่อน
`farm1/device/status` · json · **retain ✅**
```json
{"v":1,"ts":0,"seq":5,"fanFault":false,"sirenOn":false,"switchOff":false,"batt":11.62,"battLow":true,"powerLikelyOut":false,"alarmId":null,"rssi":-58,"uptime":4000,"fw":"1.0.0"}
```
**ควรเห็น:** "แรงดันแบต 11.62 V (แบตอ่อน)" สีแดง, การ์ดยังเขียว, แจ้งเตือนธรรมดา "แบตอ่อน" (มาในขั้น 6)

### G. บอร์ดขาดการติดต่อ (offline)
บอร์ดจริงจะให้ broker ส่ง `offline` แทนผ่าน LWT — MQTT Explorer จำลอง LWT ไม่ได้ ให้ส่งเองแทน:
`farm1/device/online` · raw · **retain ✅**
```
offline
```
**ควรเห็น:** การ์ดเทา "ขาดการติดต่อ" ทันที · ครบ **60 วินาที** → ปลุก "บอร์ดขาดการติดต่อ"
- กดรับทราบ → เงียบ และ **ไม่ปลุกซ้ำ** แม้รอนาน (จนกว่าบอร์ดจะกลับมา)
- บอร์ดกลับมา: ส่ง `online` (raw, retain ✅) แล้วส่ง status กรณี A → แจ้งธรรมดา "บอร์ดกลับมาออนไลน์"

วิธีที่ 2 (ทดสอบ watchdog 120 วินาที): ส่ง online + status กรณี A แล้ว **ไม่ส่งอะไรอีก** → ครบ 2 นาทีจะปลุก "บอร์ดขาดการติดต่อ"

### H. alarm ค้างหลังบอร์ดรีสตาร์ต (PROTOCOL v2)
1. ส่ง alarm active กรณี B แต่เปลี่ยน id เป็น `b1-9` (retain ✅) → แอพปลุก
2. **ไม่ต้องกดรับทราบ** — จำลองบอร์ดที่รีบูตแล้วจำ alarm เก่าไม่ได้: ส่ง status กรณี A (`alarmId: null`) **2 ครั้ง**
**ควรเห็น:** ครั้งแรกยังดังอยู่, ครั้งที่สองหยุดเอง + แจ้ง "บอร์ดรีสตาร์ต เหตุเดิมสิ้นสุด" · ปิดแล้วเปิดแอพใหม่ก็ไม่ปลุก b1-9 ซ้ำ

### I. ทดสอบระบบ (cmd test)
1. ในแอพกด **"ทดสอบระบบ"** → ใน MQTT Explorer จะเห็น `farm1/device/cmd` = `{"v":1,"cmd":"test"}` (ไม่ retained)
2. ทำตัวเป็นบอร์ดตอบกลับ — `farm1/device/alarm` · json · **retain ✅**
```json
{"v":1,"id":"b1-10","type":"TEST","state":"active","startedAt":0,"clearedAt":null,"sirenOn":false,"switchOff":false,"powerLikelyOut":false,"batt":13.60}
```
และ status กรณี A แต่เปลี่ยน `"alarmId":"b1-10"`
**ควรเห็น:** ปลุก "ทดสอบระบบ" (การ์ดไม่แดง) · กดรับทราบ → มี ack id `b1-10` (บอร์ดจริงจะ cleared เอง)

### J. ซิงก์ ack ข้ามเครื่อง (ใช้แทนมือถือเครื่องที่ 2)
ระหว่างที่แอพกำลังปลุก alarm id `X` ให้ส่ง:
`farm1/alarm/ack` · json · **retain ✅**
```json
{"v":1,"alarmId":"X","by":"มือถือแม่","ts":0}
```
(เปลี่ยน `X` เป็น id จริง) **ควรเห็น:** หยุดปลุก + "รับทราบโดย มือถือแม่"

## 4. ยังไม่มีในเวอร์ชันนี้ (ขั้น 4)
- ประวัติ / หน้าตรวจความพร้อม / คู่มือ ColorOS (ขั้น 6)
- watchdog ตอนจอดับนานมาก (Doze) ยังไม่ได้เสริมด้วย AlarmManager (ขั้น 5)
