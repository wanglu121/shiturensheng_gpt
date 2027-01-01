package cn.shitu.store

import androidx.room.*

import android.content.Context
import cn.shitu.domain.*
import java.util.concurrent.Callable

internal fun HeadRow.domain() = WorldHead(
    WorldId(worldId), WorldVersion(version),
    SimulationMoment(GameDate(year, month), MonthPhase.fromCode(phase), sequence),
    seedHex.toULong(16), RuleVersion(ruleVersion), running, terminal
)

internal fun NoticeRow.domain() = Notice(NoticeId(noticeId), PersonId(recipient), title, body, acknowledged)

class RoomStore(private val db: GameDatabase) : WorldStore, AutoCloseable {
    private val dao = db.game()

    companion object {
        fun open(context: Context): RoomStore {
            val app = context.applicationContext
            preserveBeforeUpgrade(app)
            return RoomStore(Room.databaseBuilder(app, GameDatabase::class.java, "shitu.db").build())
        }
    }

    fun initialize(head: WorldHead, notice: Notice) = db.runInTransaction {
        val world = head.worldId.value
        if (dao.head(world) != null) return@runInTransaction
        require(head.version.value == 0L && !notice.acknowledged)
        val now = head.moment
        dao.insert(HeadRow(world, 0, now.date.year, now.date.month, now.phase.code, now.sequence,
            head.seed.hex64(), head.ruleVersion.value, head.running, head.terminal))
        dao.insert(NoticeRow(world, notice.id.value, notice.recipient.value, notice.title, notice.body, false))
    }

    override fun read(worldId: WorldId, actor: PersonId, noticeId: NoticeId): NoticeView? =
        db.runInTransaction(Callable {
            val head = dao.head(worldId.value)?.domain() ?: return@Callable null
            val row = dao.notice(worldId.value, noticeId.value) ?: return@Callable null
            if (row.recipient != actor.value) return@Callable null
            NoticeView(head.moment.date, head.moment, head.version, row.domain())
        })

    override fun <R> write(worldId: WorldId, operation: WorldWriter.() -> R): R =
        db.runInTransaction(Callable { Writer(worldId.value).operation() })

    private inner class Writer(val world: String) : WorldWriter {
        override fun reserved(id: CommandId) = db.months().first(world, id.value) != null ||
            db.decisions().receipt(world, id.value) != null
        override fun receipt(id: CommandId) = dao.receipt(world, id.value)?.let {
            CommandReceipt(id, PersonId(it.actor), it.payloadHash, WorldVersion(it.resultVersion),
                NoticeId(it.resultRef), EventId(it.eventId))
        }
        override fun head() = dao.head(world)?.domain()?.let { head ->
            val months = db.months()
            if (head.running || months.unfinished(world).isNotEmpty() || months.hasPending(world) || db.decisions().pending(world) != null)
                head.copy(running = true) else head
        }
        override fun notice(id: NoticeId) = dao.notice(world, id.value)?.domain()

        override fun commit(change: Change) {
            val (head, notice, receipt, event) = change
            check(head.worldId.value == world && event.worldId == head.worldId)
            val version = head.version.value
            check(dao.advanceVersion(world, version - 1, version, head.moment.sequence) == 1)
            val actor = receipt.actor.value
            check(dao.acknowledge(world, notice.id.value, actor) == 1)
            val command = receipt.commandId.value
            val rule = event.ruleVersion.value
            val id = event.eventId.value
            dao.insert(ReceiptRow(world, command, actor, receipt.payloadHash, version, notice.id.value, id, rule))
            dao.insert(OutboxRow(world, id, version, 1, 1, rule, command, command, event.occurredAt.wire(),
                event.canonicalJson(), "PUBLISHED"))
            dao.insert(AuditRow(world, id, event.occurredAt.wire(), actor, "ACK_NOTICE", notice.id.value,
                "DELIVERED", "ACKNOWLEDGED", rule, command, true))
        }
    }

    fun months(world: WorldId, actor: PersonId, notice: NoticeId,
        rules: List<cn.shitu.simulation.DecisionRule> = emptyList()) = MonthStore(db, world, actor, notice, rules)

    override fun close() = db.close()
}
