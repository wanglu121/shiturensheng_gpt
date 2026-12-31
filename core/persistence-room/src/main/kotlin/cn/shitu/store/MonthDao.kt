package cn.shitu.store

import androidx.room.*

@Entity(tableName = "month_runs", primaryKeys = ["worldId", "runId"],
    indices = [Index(value = ["worldId", "commandId", "ordinal"], unique = true),
        Index(value = ["worldId", "status"]), Index(value = ["worldId", "eventId"], unique = true)])
data class RunRow(
    val worldId: String, val runId: String, val commandId: String, val actor: String, val noticeId: String,
    val plan: String, val ordinal: Int, val remaining: Int, val baseVersion: Long, val targetVersion: Long,
    val year: Int, val month: Int, val phase: String, val cursor: Int, val revision: Long,
    val ruleVersion: Int, val rngVersion: Int, val checkpointHash: String, val status: String,
    val acknowledged: Boolean, val eventId: String?, val schemaVersion: Int = 1
)

@Entity(tableName = "inbox", primaryKeys = ["worldId", "consumerId", "eventId"])
data class InboxRow(val worldId: String, val consumerId: String, val eventId: String, val schemaVersion: Int = 1)

@Entity(tableName = "month_reviews", primaryKeys = ["worldId", "eventId"],
    indices = [Index(value = ["worldId", "actor", "version"], unique = true)])
data class ReviewRow(
    val worldId: String, val eventId: String, val actor: String, val version: Long, val year: Int,
    val month: Int, val noticeId: String, val acknowledged: Boolean, val schemaVersion: Int = 1
)

@Dao
interface MonthDao {
    @Insert fun insert(run: RunRow)
    @Update fun update(run: RunRow): Int
    @Insert fun insert(row: InboxRow)
    @Insert fun insert(row: ReviewRow)

    @Query("SELECT * FROM month_runs WHERE worldId=:world AND commandId=:command AND ordinal=0")
    fun first(world: String, command: String): RunRow?

    @Query("SELECT COUNT(*) FROM month_runs WHERE worldId=:world AND baseVersion=:base AND ordinal=0")
    fun starts(world: String, base: Long): Long

    @Query("SELECT EXISTS(SELECT 1 FROM outbox WHERE worldId=:world AND visibilityState='PENDING_PUBLICATION')")
    fun hasPending(world: String): Boolean

    @Query("SELECT * FROM month_runs WHERE worldId=:world AND status NOT IN ('COMMITTED','ABANDONED')")
    fun unfinished(world: String): List<RunRow>

    @Query("UPDATE worlds SET running=1 WHERE worldId=:world AND version=:base AND running=0 AND terminal=0")
    fun acquire(world: String, base: Long): Int

    @Query("UPDATE worlds SET running=0 WHERE worldId=:world AND version=:base AND running=1 AND terminal=0")
    fun release(world: String, base: Long): Int

    @Query("""UPDATE worlds SET version=version+1, year=:year, month=:month, phase='MONTH_CLOSE',
        sequence=:sequence, running=:continuing WHERE worldId=:world AND version=:base AND running=1 AND terminal=0""")
    fun publishHead(world: String, base: Long, year: Int, month: Int, sequence: Long, continuing: Boolean): Int

    @Query("SELECT * FROM outbox WHERE worldId=:world AND worldVersion=:target ORDER BY eventSequence")
    fun staged(world: String, target: Long): List<OutboxRow>

    @Query("UPDATE outbox SET visibilityState='PUBLISHED' WHERE worldId=:world AND eventId=:id AND visibilityState='PENDING_PUBLICATION'")
    fun publishEvent(world: String, id: String): Int

    @Query("DELETE FROM outbox WHERE worldId=:world AND eventId=:id AND visibilityState='PENDING_PUBLICATION'")
    fun discardEvent(world: String, id: String): Int

    @Query("""SELECT r.* FROM outbox e
        JOIN worlds w ON w.worldId=e.worldId AND e.worldVersion<=w.version
        JOIN month_runs r ON r.worldId=e.worldId AND r.eventId=e.eventId AND r.targetVersion=e.worldVersion
        LEFT JOIN inbox i ON i.worldId=e.worldId AND i.eventId=e.eventId AND i.consumerId=:consumer
        WHERE e.worldId=:world AND e.visibilityState='PUBLISHED' AND r.status='COMMITTED' AND i.eventId IS NULL
        ORDER BY e.worldVersion, e.eventSequence LIMIT 1""")
    fun nextReview(world: String, consumer: String): RunRow?

    @Query("""SELECT r.* FROM month_reviews r JOIN worlds w ON w.worldId=r.worldId AND r.version<=w.version
        WHERE r.worldId=:world AND r.actor=:actor AND r.noticeId=:notice ORDER BY r.version DESC LIMIT :limit OFFSET :offset""")
    fun reviews(world: String, actor: String, notice: String, limit: Int, offset: Int): List<ReviewRow>
}
