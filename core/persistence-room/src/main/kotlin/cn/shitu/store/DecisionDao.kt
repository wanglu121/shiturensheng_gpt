package cn.shitu.store

import androidx.room.*
import cn.shitu.domain.*
import cn.shitu.simulation.*

@Entity(tableName = "pending_decisions", primaryKeys = ["worldId"])
data class PendingRow(val worldId: String, val runId: String, val pendingId: String, val taskId: String,
    val revision: Int, val actor: String, val actions: String, val subject: String, val available: Int,
    val issuedAt: String, val nonce: String, val status: String = "PENDING", val schemaVersion: Int = 1)

internal fun PendingPlayerDecision.row() = PendingRow(world.value, run.value, id.value, task.value, revision,
    actor.value, allowed.joinToString(",") { it.name }, visibleSubject, available, issuedAt.wire(), nonce)

// The immutable journal entry is also the staging receipt. It survives publication.
@Entity(tableName = "decision_journal", primaryKeys = ["worldId", "commandId"], indices = [
    Index(value = ["worldId", "runId", "revision"], unique = true),
    Index(value = ["worldId", "pendingId"], unique = true)])
data class DecisionRow(val worldId: String, val commandId: String, val runId: String, val pendingId: String,
    val revision: Int, val nonce: String, val actor: String, val action: String, val taskId: String,
    val eventId: String, val cost: Int, val balance: Int, val year: Int, val month: Int, val sequence: Long,
    val checksum: String, val schemaVersion: Int = 1) {
    fun receipt(): DecisionReceipt {
        val cmd = PauseCommandEnvelope(CommandId(commandId), WorldId(worldId), RunId(runId),
            PendingDecisionId(pendingId), revision - 1, nonce, PersonId(actor), Reply.valueOf(action))
        val at = SimulationMoment(GameDate(year, month), MonthPhase.MATTER_AND_PROJECT, sequence)
        return DecisionReceipt(cmd, TaskId(taskId), EventId(eventId), cost, balance, at).also {
            check(it.row() == this) { "Invalid decision journal" }
        }
    }
}

internal fun DecisionReceipt.row() = DecisionRow(command.worldId.value, command.commandId.value,
    command.runId.value, command.pendingId.value, revision, command.decisionNonce, command.actorId.value,
    command.payload.name, task.value, event.value, cost, balance, at.date.year, at.date.month, at.sequence, fingerprint())

internal fun DecisionReceipt.staged(run: MonthRun) = OutboxRow(command.worldId.value, event.value,
    run.target.value, at.sequence + 1, 1, run.base.ruleVersion.value, command.commandId.value, run.id.value,
    at.wire(), """{"action":"${command.payload.name}","actor":${command.actorId.quoted()},"balance":$balance,"cost":$cost,"eventId":${event.quoted()},"taskId":${task.quoted()},"type":"PLAYER_RESPONDED"}""",
    "PENDING_PUBLICATION")

@Dao
interface DecisionDao {
    @Insert fun insert(row: DecisionRow)
    @Insert fun insert(row: PendingRow)
    @Query("DELETE FROM pending_decisions WHERE worldId=:world") fun clear(world: String): Int
    @Query("SELECT * FROM pending_decisions WHERE worldId=:world") fun pending(world: String): PendingRow?
    @Query("SELECT * FROM decision_journal WHERE worldId=:world AND runId=:run ORDER BY revision")
    fun entries(world: String, run: String): List<DecisionRow>
    @Query("SELECT * FROM decision_journal WHERE worldId=:world AND commandId=:key")
    fun receipt(world: String, key: String): DecisionRow?
}
