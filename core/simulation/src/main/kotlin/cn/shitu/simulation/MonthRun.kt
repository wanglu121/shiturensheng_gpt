package cn.shitu.simulation

import cn.shitu.domain.*

enum class AdvancePlan(val months: Int) {
    ONE_MONTH(1), THREE_MONTHS(3), TWELVE_MONTHS(12), UNTIL_NEXT_PLAYER_DECISION(1);

    // With no blocking task the last plan stops at the next month boundary.
    fun payloadHash() = Digest.hash("""{"plan":"$name","type":"ADVANCE_TIME"}""")
}

data class MonthSummary(
    val world: WorldId, val run: RunId, val command: CommandId, val actor: PersonId,
    val notice: NoticeId, val acknowledged: Boolean, val moment: SimulationMoment,
    val version: WorldVersion, val rule: RuleVersion, val eventId: EventId
) {
    fun canonicalJson() = """{"acknowledged":$acknowledged,"actor":${actor.quoted()},"causationId":${command.quoted()},"eventId":${eventId.quoted()},"moment":"${moment.wire()}","noticeId":${notice.quoted()},"ruleVersion":${rule.value},"runId":${run.quoted()},"type":"MONTH_CLOSED","worldId":${world.quoted()},"worldVersion":${version.value}}"""
}

// A durable cursor is the count of fully completed phases, never the phase about to be written.
// A paused task leaves cursor unchanged. Each durable response advances the staging revision.
data class MonthRun(
    val base: WorldHead, val notice: Notice, val command: CommandId, val plan: AdvancePlan,
    val ordinal: Int = 0, val cursor: Int = 0,
    val rules: List<DecisionRule> = emptyList(), val journal: List<DecisionReceipt> = emptyList(),
    val stopAfterMonth: Boolean = false
) {
    init {
        require(!base.terminal && base.moment.phase == MonthPhase.MONTH_CLOSE)
        require(ordinal in 0 until plan.months && cursor in 0..MonthPhase.pipeline.size)
    }

    val date = GameCalendar.addMonths(base.moment.date, 1)
    val target = base.version.next()
    val remaining = plan.months - ordinal - 1
    val phase = MonthPhase.pipeline.getOrNull(cursor)
    val id = RunId(Digest.stableId(base.seed, "MONTH_RUN", command, base.moment, ordinal.toLong()))
    val revision get() = cursor + journal.size
    val status get() = when {
        pending() != null -> "PAUSED_FOR_PLAYER"
        cursor == 0 -> "CREATED"
        phase == null -> "COMMITTING"
        else -> "CHECKPOINTED"
    }

    private fun phaseHash() = Digest.hex(Digest.framed("SHITU-MONTH-V1",
        base.worldId.value, base.seed.hex64(), base.ruleVersion.value.toString(), base.moment.wire(),
        base.version.value.toString(), target.value.toString(), command.value, plan.payloadHash(),
        id.value, ordinal.toString(), remaining.toString(), cursor.toString(), phase?.code ?: "DONE",
        notice.id.value, notice.recipient.value, notice.acknowledged.toString(), "SplitMix64-v1", "0"))

    fun checkpointHash(): String {
        val tasks = scheduled()
        if (tasks.isEmpty() && journal.isEmpty() && !stopAfterMonth) return phaseHash() // v2 compatibility
        val registry = tasks.map { task -> Digest.hex(Digest.framed("TASK", task.task.value, task.actor.value,
            task.priority.toString(), task.subject, task.choices.sortedBy { it.name }.joinToString())) }
        return Digest.hex(Digest.framed("DECISION-CHECKPOINT-V1", phaseHash(), stopAfterMonth.toString(),
            *registry.toTypedArray(), *journal.map { it.fingerprint() }.toTypedArray()))
    }

    fun step(): MonthRun {
        check(pending() == null) { "Pending decision" }
        val current = checkNotNull(phase) { "Already at publication boundary" }
        val due = SimulationMoment(date, current, 0)
        val tasks = if (current == MonthPhase.MONTH_CLOSE) {
            val task = TaskId(Digest.stableId(base.seed, "MONTH_SUMMARY", id, due, 0))
            listOf(SimulationTask(base.worldId, task, task.value, due, 0, OverduePolicy.EXECUTE))
        } else emptyList()
        val next = PhaseQueue.step(Checkpoint(base.worldId, date, current, tasks), 1) { _, _ -> emptyList() }
        check(next.pending.isEmpty() && next.history.all { it.status == TaskStatus.COMPLETED })
        return copy(cursor = if (next.finished) MonthPhase.pipeline.size else next.phase.order)
    }

    fun summary(): MonthSummary {
        check(phase == null) { "Unfinished month" }
        val at = SimulationMoment(date, MonthPhase.MONTH_CLOSE, 1)
        val event = EventId(Digest.stableId(base.seed, "MONTH_CLOSED", id, at, 0))
        return MonthSummary(base.worldId, id, command, notice.recipient, notice.id, notice.acknowledged,
            at, target, base.ruleVersion, event)
    }

    fun publishedHead(): WorldHead = base.copy(version = target, moment = summary().moment, running = false)

    fun following(): MonthRun? = if (remaining == 0) null
        else MonthRun(publishedHead(), notice, command, plan, ordinal + 1)
}
