package cn.shitu.domain

data class WorldHead(
    val worldId: WorldId, val version: WorldVersion, val moment: SimulationMoment,
    val seed: ULong, val ruleVersion: RuleVersion, val running: Boolean = false, val terminal: Boolean = false
)

data class Notice(
    val id: NoticeId, val recipient: PersonId, val title: String, val body: String,
    val acknowledged: Boolean = false
)

data class CommandEnvelope<T>(
    val commandId: CommandId, val worldId: WorldId, val actor: PersonId,
    val issuedAt: SimulationMoment, val expectedWorldVersion: WorldVersion, val payload: T
)

// The wire schema contains only NFC IDs (no control characters), stable codes and integers.
fun EntityId.quoted(): String = buildString {
    append(34.toChar())
    value.forEach { if (it.code == 34 || it.code == 92) append(92.toChar()); append(it) }
    append(34.toChar())
}

data class Acknowledge(val noticeId: NoticeId) {
    fun canonicalHash() = Digest.hash("""{"noticeId":${noticeId.quoted()},"type":"ACK_NOTICE"}""")
}

enum class Rejection {
    COMMAND_ID_REUSED, WORLD_VERSION_CONFLICT, WORLD_BUSY, WORLD_ENDED, NOT_AVAILABLE, ALREADY_ACKNOWLEDGED
}

sealed interface CommandResult
data class Rejected(val reason: Rejection) : CommandResult
data class CommandReceipt(
    val commandId: CommandId, val actor: PersonId, val payloadHash: String,
    val resultingWorldVersion: WorldVersion, val resultRef: NoticeId, val eventId: EventId
) : CommandResult

data class DomainEvent(
    val eventId: EventId, val worldId: WorldId, val worldVersion: WorldVersion,
    val causationId: CommandId, val occurredAt: SimulationMoment, val ruleVersion: RuleVersion,
    val actor: PersonId, val target: NoticeId
) {
    // Fixed field order is UTF-8 lexicographic; title, prose, and wall clock are deliberately absent.
    fun canonicalJson() = """{"actor":${actor.quoted()},"causationId":${causationId.quoted()},"eventId":${eventId.quoted()},"moment":"${occurredAt.wire()}","noticeId":${target.quoted()},"ruleVersion":${ruleVersion.value},"type":"NOTICE_ACKNOWLEDGED","worldId":${worldId.quoted()},"worldVersion":${worldVersion.value}}"""
}

data class Change(val head: WorldHead, val notice: Notice, val receipt: CommandReceipt, val event: DomainEvent)

// All lookups and the commit share a world-scoped transaction. A thrown exception rolls back the entire call.
interface WorldStore {
    fun <R> write(worldId: WorldId, operation: WorldWriter.() -> R): R
    fun read(worldId: WorldId, actor: PersonId, noticeId: NoticeId): NoticeView?
}

interface WorldWriter {
    fun receipt(id: CommandId): CommandReceipt?
    fun reserved(id: CommandId): Boolean = false
    fun head(): WorldHead?
    fun notice(id: NoticeId): Notice?
    fun commit(change: Change)
}

data class NoticeView(val date: GameDate, val moment: SimulationMoment, val version: WorldVersion, val notice: Notice)

class AcknowledgeNotice(private val store: WorldStore) {
    operator fun invoke(cmd: CommandEnvelope<Acknowledge>): CommandResult = store.write(cmd.worldId) {
        val hash = cmd.payload.canonicalHash()
        if (reserved(cmd.commandId)) return@write Rejected(Rejection.COMMAND_ID_REUSED)
        val previous = receipt(cmd.commandId)
        if (previous != null) {
            return@write if (previous.actor == cmd.actor && previous.payloadHash == hash) previous
                else Rejected(Rejection.COMMAND_ID_REUSED)
        }
        val head = head() ?: return@write Rejected(Rejection.NOT_AVAILABLE)
        if (head.version != cmd.expectedWorldVersion) return@write Rejected(Rejection.WORLD_VERSION_CONFLICT)
        if (head.running) return@write Rejected(Rejection.WORLD_BUSY)
        if (head.terminal) return@write Rejected(Rejection.WORLD_ENDED)
        val notice = notice(cmd.payload.noticeId)?.takeIf { it.recipient == cmd.actor }
            ?: return@write Rejected(Rejection.NOT_AVAILABLE)
        if (notice.acknowledged) return@write Rejected(Rejection.ALREADY_ACKNOWLEDGED)

        val moment = head.moment.copy(sequence = Math.addExact(head.moment.sequence, 1L))
        val eventId = EventId(Digest.stableId(head.seed, "NOTICE_ACKNOWLEDGED", cmd.commandId, moment, 0))
        val version = head.version.next()
        val receipt = CommandReceipt(cmd.commandId, cmd.actor, hash, version, notice.id, eventId)
        val event = DomainEvent(eventId, head.worldId, version, cmd.commandId, moment, head.ruleVersion, cmd.actor, notice.id)
        commit(Change(head.copy(version = version, moment = moment), notice.copy(acknowledged = true), receipt, event))
        receipt
    }
}
