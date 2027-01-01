package cn.shitu.store

import cn.shitu.domain.*
import cn.shitu.simulation.*
import java.util.concurrent.Callable

data class Progress(
    val command: CommandId, val run: RunId, val revision: Int, val plan: AdvancePlan,
    val completed: Int, val goal: GameDate, val phase: MonthPhase?,
    val pending: PendingPlayerDecision?, val canAbandon: Boolean, val stopping: Boolean
)

data class MonthReview(val date: GameDate, val acknowledged: Boolean, val version: WorldVersion,
    val responses: Int, val spent: Int)
data class DeskSnapshot(
    val active: NoticeView, val progress: Progress?, val terminal: Boolean, val recoveryRequired: Boolean,
    val reviews: List<MonthReview>, val hasMore: Boolean, val nextCommand: CommandId
)

data class PlanReceipt(val command: CommandId, val firstRun: RunId)
data class StartResult(val receipt: PlanReceipt? = null, val rejection: Rejection? = null)

private fun MonthRun.row() = RunRow(
    base.worldId.value, id.value, command.value, notice.recipient.value, notice.id.value, plan.name, ordinal,
    remaining, base.version.value, target.value, date.year, date.month, phase?.code ?: "DONE", cursor,
    revision.toLong(), base.ruleVersion.value, 1, checkpointHash(), status, notice.acknowledged,
    if (phase == null) summary().eventId.value else null, stopAfterMonth = stopAfterMonth
)

private fun MonthRun.progress() = Progress(command, id, revision, plan, ordinal,
    GameCalendar.addMonths(date, remaining.toLong()), phase, pending(), journal.isEmpty(), stopAfterMonth)

private fun MonthSummary.staged(count: Int) = OutboxRow(world.value, eventId.value, version.value, count + 1L, 1, rule.value,
    command.value, run.value, moment.wire(), canonicalJson(), "PENDING_PUBLICATION")

// This development world has one authorized actor, bound to its immutable seed notice.
class MonthStore internal constructor(
    private val db: GameDatabase, private val worldId: WorldId, private val actor: PersonId,
    private val noticeId: NoticeId, private val rules: List<DecisionRule>
) {
    private val world = worldId.value
    private val game = db.game()
    private val dao = db.months()
    private val decisions = db.decisions()
    private fun <T> transaction(body: () -> T): T = db.runInTransaction(Callable { body() })
    private fun active() = checkNotNull(game.head(world)).domain()
    private fun notice() = checkNotNull(game.notice(world, noticeId.value)).domain().also {
        check(it.recipient == actor)
    }

    // Reconstruct only from the locked active snapshot. Never trust a cursor or a staged payload alone.
    private fun restore(head: WorldHead, source: Notice): MonthRun? {
        val rows = dao.unfinished(world)
        if (!head.running) {
            check(rows.isEmpty() && !dao.hasPending(world) && decisions.pending(world) == null)
            return null
        }
        val saved = checkNotNull(rows.singleOrNull())
        val run = MonthRun(head, source, CommandId(saved.commandId), AdvancePlan.valueOf(saved.plan),
            saved.ordinal, saved.cursor, rules, stopAfterMonth = saved.stopAfterMonth)
            .replay(decisions.entries(world, saved.runId).map { it.receipt() })
        check(decisions.pending(world) == run.pending()?.row()) { "Invalid decision projection" }
        check(run.row() == saved) { "Invalid checkpoint" }
        val expected = run.journal.map { it.staged(run) } +
            if (run.phase == null) listOf(run.summary().staged(run.journal.size)) else emptyList()
        check(dao.staged(world, run.target.value) == expected) { "Invalid staged events" }
        return run
    }

    fun snapshot(page: Int = 0): DeskSnapshot = transaction {
        require(page >= 0)
        val head = active()
        val source = notice()
        var damaged = false
        val progress = try {
            restore(head, source)?.progress()
        } catch (e: RuntimeException) {
            if (e !is IllegalStateException && e !is IllegalArgumentException && e !is ArithmeticException) throw e
            damaged = true
            null
        }
        val reviews = dao.reviews(world, actor.value, noticeId.value, PAGE + 1, Math.multiplyExact(page, PAGE))
        DeskSnapshot(NoticeView(head.moment.date, head.moment, head.version, source), progress, head.terminal,
            damaged,
                        reviews.take(PAGE).map { (row, responses, spent) ->
                MonthReview(GameDate(row.year, row.month), row.acknowledged, WorldVersion(row.version), responses, spent)
            },
            reviews.size > PAGE, CommandId("advance:${head.version.value}:${dao.starts(world, head.version.value)}"))
    }

    fun begin(cmd: CommandEnvelope<AdvancePlan>): StartResult = transaction {
        fun reject(reason: Rejection) = StartResult(rejection = reason)
        if (cmd.worldId != worldId || cmd.actor != actor) return@transaction reject(Rejection.NOT_AVAILABLE)
        val key = cmd.commandId.value
        val first = dao.first(world, key)
        if (first != null) {
            if (first.actor != actor.value || first.noticeId != noticeId.value || first.plan != cmd.payload.name)
                return@transaction reject(Rejection.COMMAND_ID_REUSED)
            return@transaction StartResult(PlanReceipt(cmd.commandId, RunId(first.runId)))
        }
        if (game.receipt(world, key) != null || decisions.receipt(world, key) != null) return@transaction reject(Rejection.COMMAND_ID_REUSED)
        val head = active()
        if (head.version != cmd.expectedWorldVersion || head.moment != cmd.issuedAt)
            return@transaction reject(Rejection.WORLD_VERSION_CONFLICT)
        if (head.terminal) return@transaction reject(Rejection.WORLD_ENDED)
        if (head.running || dao.unfinished(world).isNotEmpty() || dao.hasPending(world) || decisions.pending(world) != null)
            return@transaction reject(Rejection.WORLD_BUSY)
        val source = game.notice(world, noticeId.value)?.takeIf { it.recipient == actor.value }
            ?: return@transaction reject(Rejection.NOT_AVAILABLE)
        // Reject an impossible batch before taking the write lock.
        GameCalendar.addMonths(head.moment.date, cmd.payload.months.toLong())
        Math.addExact(head.version.value, cmd.payload.months.toLong())
        val run = MonthRun(head, source.domain(), cmd.commandId, cmd.payload, rules = rules)
        check(dao.acquire(world, head.version.value) == 1)
        dao.insert(run.row())
        StartResult(PlanReceipt(cmd.commandId, run.id))
    }

    fun respond(cmd: PauseCommandEnvelope): PauseResult = transaction {
        fun denied(error: PauseError) = PauseResult.Denied(error)
        if (cmd.worldId != worldId || cmd.actorId != actor || notice().recipient != actor)
            return@transaction denied(PauseError.NOT_AVAILABLE)
        val key = cmd.commandId.value
        decisions.receipt(world, key)?.receipt()?.let { old ->
            return@transaction if (old.command == cmd) PauseResult.Saved(old) else denied(PauseError.COMMAND_ID_REUSED)
        }
        if (game.receipt(world, key) != null || dao.first(world, key) != null)
            return@transaction denied(PauseError.COMMAND_ID_REUSED)
        val run = restore(active(), notice()) ?: return@transaction denied(PauseError.STALE_DECISION)
        val result = run.decide(cmd)
        if (result is PauseResult.Saved) {
            val next = run.copy(journal = run.journal + result.receipt)
            decisions.insert(result.receipt.row())
            game.insert(result.receipt.staged(run))
            check(decisions.clear(world) == 1)
            next.pending()?.let { decisions.insert(it.row()) }
            check(dao.update(next.row()) == 1)
        }
        result
    }

    // Every invocation commits exactly one phase or one publication, not an entire batch.
    fun step(expected: Progress, stopAfterMonth: Boolean = false): Progress? = transaction {
        val run = checkNotNull(restore(active(), notice()))
        check(run.progress() == expected) { "Stale cursor" }
        if (stopAfterMonth && run.ordinal > 0 && run.cursor == 0) {
            discard(run)
            return@transaction null
        }
        if (run.phase != null) {
            val next = run.step().copy(stopAfterMonth = run.stopAfterMonth || stopAfterMonth)
            next.pending()?.let { decisions.insert(it.row()) }
            if (next.phase == null) game.insert(next.summary().staged(next.journal.size))
            check(dao.update(next.row()) == 1)
            return@transaction next.progress()
        }

        val event = run.summary()
        val next = if (stopAfterMonth || run.stopAfterMonth) null else run.following()
        val key = event.command.value
        val id = event.eventId.value
        check(dao.publishHead(world, run.base.version.value, run.date.year, run.date.month,
            event.moment.sequence, next != null) == 1)
        for (reply in run.journal) {
            check(dao.publishEvent(world, reply.event.value) == 1)
            game.insert(AuditRow(world, reply.event.value, reply.at.wire(), actor.value, "PLAYER_RESPONDED",
                reply.task.value, "PENDING", reply.command.payload.name, event.rule.value, reply.command.commandId.value, true))
        }
        check(dao.publishEvent(world, id) == 1)
        check(dao.update(run.row().copy(status = "COMMITTED")) == 1)
        game.insert(AuditRow(world, id, event.moment.wire(), actor.value, "ADVANCE_TIME", run.id.value,
            run.base.moment.wire(), event.moment.wire(), event.rule.value, key, true))
        // The first run is the stable acceptance receipt; the first publication records its result.
        if (run.ordinal == 0) game.insert(ReceiptRow(world, key, actor.value, run.plan.payloadHash(),
            run.target.value, run.id.value, id, event.rule.value))
        if (next != null) dao.insert(next.row())
        next?.progress()
    }

    // The guard must also cover the stop-at-boundary path.
    fun abandon(expected: Progress) = transaction {
        val run = checkNotNull(restore(active(), notice()))
        check(run.progress() == expected)
        discard(run)
    }

    private fun discard(run: MonthRun) {
        check(run.journal.isEmpty()) { "Confirmed decisions cannot be discarded" }
        if (run.pending() != null) check(decisions.clear(world) == 1)
        if (run.phase == null) check(dao.discardEvent(world, run.summary().eventId.value) == 1)
        check(dao.update(run.row().copy(status = "ABANDONED")) == 1)
        check(dao.release(world, run.base.version.value) == 1)
    }

    // One event per transaction: a failed projection cannot move the inbox ahead of the review.
    fun deliverNext(): Boolean = transaction {
        val row = dao.nextReview(world, CONSUMER) ?: return@transaction false
        val id = checkNotNull(row.eventId)
        dao.insert(InboxRow(world, CONSUMER, id))
        dao.insert(ReviewRow(world, id, row.actor, row.targetVersion, row.year, row.month, row.noticeId, row.acknowledged))
        true
    }

    companion object {
        private const val PAGE = 12
        private const val CONSUMER = "month-review-v1"
    }
}
