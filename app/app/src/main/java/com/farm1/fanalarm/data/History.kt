package com.farm1.fanalarm.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.farm1.fanalarm.core.alarm.HistoryEntry
import com.farm1.fanalarm.core.alarm.Ring
import com.farm1.fanalarm.core.alarm.details
import kotlinx.coroutines.flow.Flow
import java.util.Locale

enum class EventKind { ALARM_STARTED, TEST_STARTED, CLEARED, ACKED, STALE_ENDED, BOARD_LOST, BOARD_BACK, BATT_LOW }

@Entity(tableName = "events", indices = [Index(value = ["dedupKey"], unique = true), Index("at")])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val kind: EventKind,
    val alarmId: String?,
    val title: String,
    val detail: String?,
    /**
     * Retained messages come back after every reconnect / app restart; one row per alarm event only.
     * null = no dedup (SQLite allows many NULLs in a unique index).
     */
    val dedupKey: String?,
)

@Dao
interface EventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(e: EventEntity)

    @Query("SELECT * FROM events ORDER BY at DESC, id DESC LIMIT 1000")
    fun recent(): Flow<List<EventEntity>>

    @Query("DELETE FROM events WHERE at < :before")
    suspend fun deleteOlderThan(before: Long)
}

@Database(entities = [EventEntity::class], version = 1, exportSchema = false)
abstract class HistoryDb : RoomDatabase() {
    abstract fun events(): EventDao
}

class HistoryRepository(context: Context) {
    private val dao = Room.databaseBuilder(context, HistoryDb::class.java, "history.db").build().events()

    val recent: Flow<List<EventEntity>> = dao.recent()

    suspend fun record(entry: HistoryEntry, now: Long) {
        dao.insert(toEntity(entry, now))
    }

    /** Keep 90 days. */
    suspend fun prune(now: Long) = dao.deleteOlderThan(now - RETENTION_MS)

    companion object {
        const val RETENTION_MS = 90L * 24 * 60 * 60 * 1000

        fun toEntity(entry: HistoryEntry, now: Long): EventEntity = when (entry) {
            is HistoryEntry.AlarmStarted -> {
                val a = entry.alarm
                EventEntity(
                    at = a.startedAt.takeIf { it > 0 }?.times(1000) ?: now,
                    kind = if (a.isTest) EventKind.TEST_STARTED else EventKind.ALARM_STARTED,
                    alarmId = a.id,
                    title = if (a.isTest) "ทดสอบระบบ" else "เริ่มเตือน: พัดลมดับ",
                    detail = Ring.Farm(a).details().joinToString(" · "),
                    dedupKey = "start:${a.id}",
                )
            }
            is HistoryEntry.AlarmCleared -> EventEntity(
                at = entry.alarm.clearedAt?.takeIf { it > 0 }?.times(1000) ?: now,
                kind = EventKind.CLEARED,
                alarmId = entry.alarm.id,
                title = if (entry.alarm.isTest) "ทดสอบระบบเสร็จ" else "พัดลมกลับมาทำงาน",
                detail = null,
                dedupKey = "clear:${entry.alarm.id}",
            )
            is HistoryEntry.Acked -> EventEntity(
                at = entry.ts.takeIf { it > 0 }?.times(1000) ?: now,
                kind = EventKind.ACKED,
                alarmId = entry.alarmId,
                title = "รับทราบโดย ${entry.by}",
                detail = null,
                dedupKey = "ack:${entry.alarmId}",
            )
            is HistoryEntry.StaleEnded -> EventEntity(
                at = now, kind = EventKind.STALE_ENDED, alarmId = entry.alarm.id,
                title = "เหตุสิ้นสุด (บอร์ดรีสตาร์ต)", detail = null, dedupKey = "stale:${entry.alarm.id}",
            )
            HistoryEntry.BoardLost -> EventEntity(
                at = now, kind = EventKind.BOARD_LOST, alarmId = null,
                title = "บอร์ดขาดการติดต่อ", detail = null, dedupKey = null,
            )
            HistoryEntry.BoardBack -> EventEntity(
                at = now, kind = EventKind.BOARD_BACK, alarmId = null,
                title = "บอร์ดกลับมาออนไลน์", detail = null, dedupKey = null,
            )
            is HistoryEntry.BattLow -> EventEntity(
                at = now, kind = EventKind.BATT_LOW, alarmId = null,
                title = "แบตอ่อน",
                detail = entry.batt?.let { String.format(Locale.US, "%.2f V", it) },
                dedupKey = null,
            )
        }
    }
}
