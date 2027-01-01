package cn.shitu.simulation

import cn.shitu.domain.*

// Registered tasks in this slice consume only a simulated allowance. No RNG stream is opened.
enum class Reply(val cost: Int) { RECORD(0), VERIFY(1) }
data class DecisionRule(val task: TaskId, val actor: PersonId, val priority: Int,
    val subject: String, val choices: Set<Reply>) {
    init { require(subject.isNotBlank() && Reply.RECORD in choices) }
}

data class PauseCommandEnvelope(
    val commandId: CommandId, val worldId: WorldId, val runId: RunId, val pendingId: PendingDecisionId,
    val expectedStagingRevision: Int, val decisionNonce: String, val actorId: PersonId, val payload: Reply
) {
    fun fingerprint() = Digest.hex(Digest.framed("SHITU-PAUSE-V1", commandId.value, worldId.value,
        runId.value, pendingId.value, expectedStagingRevision.toString(), decisionNonce, actorId.value, payload.name))
}

data class PendingPlayerDecision(
    val world: WorldId, val run: RunId, val id: PendingDecisionId, val task: TaskId, val revision: Int,
    val actor: PersonId, val allowed: List<Reply>, val visibleSubject: String, val available: Int,
    val issuedAt: SimulationMoment, val nonce: String
) {
    fun command(action: Reply) = PauseCommandEnvelope(CommandId("response:${id.value}"),
        world, run, id, revision, nonce, actor, action)
}

data class DecisionReceipt(val command: PauseCommandEnvelope, val task: TaskId, val event: EventId,
    val cost: Int, val balance: Int, val at: SimulationMoment) {
    val revision get() = command.expectedStagingRevision + 1
    fun fingerprint() = Digest.hex(Digest.framed("SHITU-DECIDED-V1", command.fingerprint(), task.value,
        event.value, cost.toString(), balance.toString(), at.wire()))
}

enum class PauseError { NOT_AVAILABLE, STALE_DECISION, COMMAND_ID_REUSED, ACTION_NOT_ALLOWED }
sealed interface PauseResult {
    data class Saved(val receipt: DecisionReceipt) : PauseResult
    data class Denied(val reason: PauseError) : PauseResult
}

// Only the current projection leaves the simulation. Task order is the ordinary scheduler order.
internal fun MonthRun.scheduled(): List<DecisionRule> {
    if (ordinal != 0) return emptyList()
    val due = SimulationMoment(date, MonthPhase.MATTER_AND_PROJECT, 0)
    val allowed = rules.filter { it.actor == notice.recipient }
    require(allowed.distinctBy { it.task }.size == allowed.size)
    return allowed.sortedWith(compareBy(PhaseQueue.order) {
        SimulationTask(base.worldId, it.task, it.task.value, due, it.priority, OverduePolicy.EXECUTE)
    })
}

fun MonthRun.pending(): PendingPlayerDecision? {
    if (phase != MonthPhase.MATTER_AND_PROJECT) return null
    val task = scheduled().getOrNull(journal.size) ?: return null
    val moment = SimulationMoment(date, phase, journal.size.toLong())
    val available = journal.lastOrNull()?.balance ?: 1
    val nonce = Digest.hex(Digest.framed("PAUSE-V1", copy(stopAfterMonth = false).checkpointHash(), task.task.value))
    return PendingPlayerDecision(base.worldId, id, PendingDecisionId(nonce.take(32)), task.task, revision,
        task.actor, Reply.entries.filter { it in task.choices && it.cost <= available },
        task.subject, available, moment, nonce)
}

fun MonthRun.decide(cmd: PauseCommandEnvelope): PauseResult {
    if (cmd.worldId != base.worldId || cmd.actorId != notice.recipient)
        return PauseResult.Denied(PauseError.NOT_AVAILABLE)
    journal.find { it.command.commandId == cmd.commandId }?.let {
        return if (it.command == cmd) PauseResult.Saved(it) else PauseResult.Denied(PauseError.COMMAND_ID_REUSED)
    }
    val p = pending()
    if (p == null || cmd.runId != id || cmd.pendingId != p.id || cmd.expectedStagingRevision != revision ||
        cmd.decisionNonce != p.nonce) return PauseResult.Denied(PauseError.STALE_DECISION)
    if (cmd.payload !in p.allowed) return PauseResult.Denied(PauseError.ACTION_NOT_ALLOWED)
    val event = EventId(Digest.stableId(base.seed, "PLAYER_RESPONDED", p.id, p.issuedAt, 0))
    return PauseResult.Saved(DecisionReceipt(cmd, p.task, event, cmd.payload.cost, p.available - cmd.payload.cost, p.issuedAt))
}

// Replay just the decision boundary, never earlier phases. Compare every stored effect, not merely the count.
fun MonthRun.replay(entries: List<DecisionReceipt>): MonthRun {
    check(journal.isEmpty())
    val boundary = MonthPhase.MATTER_AND_PROJECT.order
    if (cursor < boundary) { check(entries.isEmpty()); return this }
    var current = copy(cursor = boundary)
    for (entry in entries) {
        check(entry.command.expectedStagingRevision == current.revision)
        check(current.decide(entry.command) == PauseResult.Saved(entry))
        current = current.copy(journal = current.journal + entry)
    }
    check(cursor == boundary || current.pending() == null)
    return current.copy(cursor = cursor)
}
