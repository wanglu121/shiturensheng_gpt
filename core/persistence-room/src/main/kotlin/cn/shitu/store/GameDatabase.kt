package cn.shitu.store

import androidx.room.*

@Entity(tableName = "worlds", primaryKeys = ["worldId"])
data class HeadRow(
    val worldId: String, val version: Long, val year: Int, val month: Int, val phase: String,
    val sequence: Long, val seedHex: String, val ruleVersion: Int, val running: Boolean,
    val terminal: Boolean, val schemaVersion: Int = 1
)

@Entity(tableName = "notices", primaryKeys = ["worldId", "noticeId"])
data class NoticeRow(
    val worldId: String, val noticeId: String, val recipient: String, val title: String,
    val body: String, val acknowledged: Boolean, val schemaVersion: Int = 1
)

@Entity(tableName = "receipts", primaryKeys = ["worldId", "commandId"])
data class ReceiptRow(
    val worldId: String, val commandId: String, val actor: String, val payloadHash: String,
    val resultVersion: Long, val resultRef: String, val eventId: String, val ruleVersion: Int,
    val scope: String = "ACTIVE", val schemaVersion: Int = 1
)

@Entity(tableName = "outbox", primaryKeys = ["worldId", "eventId"],
    indices = [Index(value = ["worldId", "worldVersion", "eventSequence"], unique = true)])
data class OutboxRow(
    val worldId: String, val eventId: String, val worldVersion: Long, val eventSequence: Long,
    val payloadVersion: Int, val ruleVersion: Int, val causationId: String, val correlationId: String,
    val occurredAt: String, val payload: String, val visibilityState: String, val schemaVersion: Int = 1
)

@Entity(tableName = "audit", primaryKeys = ["worldId", "eventId"])
data class AuditRow(
    val worldId: String, val eventId: String, val occurredAt: String, val actor: String,
    val action: String, val target: String, val beforeState: String, val afterState: String,
    val ruleVersion: Int, val sourceCommandId: String, val playerConfirmed: Boolean, val schemaVersion: Int = 1
)

@Dao
interface GameDao {
    @Query("SELECT * FROM worlds WHERE worldId = :world")
    fun head(world: String): HeadRow?
    @Query("SELECT * FROM notices WHERE worldId = :world AND noticeId = :id")
    fun notice(world: String, id: String): NoticeRow?
    @Query("SELECT * FROM receipts WHERE worldId = :world AND commandId = :id")
    fun receipt(world: String, id: String): ReceiptRow?

    @Insert fun insert(row: HeadRow)
    @Insert fun insert(row: NoticeRow)
    @Insert fun insert(row: ReceiptRow)
    @Insert fun insert(row: OutboxRow)
    @Insert fun insert(row: AuditRow)

    @Query("UPDATE worlds SET version=:next, sequence=:sequence WHERE worldId=:world AND version=:base AND running=0 AND terminal=0")
    fun advanceVersion(world: String, base: Long, next: Long, sequence: Long): Int
    @Query("UPDATE notices SET acknowledged=1 WHERE worldId=:world AND noticeId=:id AND recipient=:actor AND acknowledged=0")
    fun acknowledge(world: String, id: String, actor: String): Int
}

@Database(entities = [HeadRow::class, NoticeRow::class, ReceiptRow::class, OutboxRow::class, AuditRow::class,
    RunRow::class, InboxRow::class, ReviewRow::class, PendingRow::class, DecisionRow::class],
    version = 3, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)])
abstract class GameDatabase : RoomDatabase() {
    abstract fun game(): GameDao
    abstract fun months(): MonthDao
    abstract fun decisions(): DecisionDao
}
