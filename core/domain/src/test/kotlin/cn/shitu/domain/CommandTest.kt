package cn.shitu.domain

import org.junit.Assert.*
import org.junit.Test

class CommandTest {
    private val world = WorldId("m0-notice")
    private val actor = PersonId("reader-1")
    private val moment = SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0)
    private val notice = Notice(NoticeId("notice-1"), actor, "归档", "本月资料已归档")
    private val head = WorldHead(world, WorldVersion(0), moment, 0uL, RuleVersion(1))
    private val cmd = CommandEnvelope(CommandId("cmd-1"), world, actor, moment, head.version, Acknowledge(notice.id))

    // Copy-on-write test adapter. A failure after writing the draft must not leak a receipt.
    private inner class Memory(var initial: WorldHead = head) : WorldStore {
        var fail = false
        val committed = mutableMapOf<WorldId, Change>()
        override fun <R> write(worldId: WorldId, operation: WorldWriter.() -> R): R {
            var draft = committed[worldId]
            val writer = object : WorldWriter {
                override fun head() = draft?.head ?: initial.copy(worldId = worldId)
                override fun notice(id: NoticeId) = (draft?.notice ?: notice).takeIf { it.id == id }
                override fun receipt(id: CommandId) = draft?.receipt?.takeIf { it.commandId == id }
                override fun commit(change: Change) {
                    check(draft == null)
                    draft = change
                    if (fail) error("injected")
                }
            }
            val result = writer.operation()
            draft?.let { committed[worldId] = it }
            return result
        }
        override fun read(worldId: WorldId, actor: PersonId, noticeId: NoticeId): NoticeView? = error("unused")
    }

    private val memory = Memory()
    private val run = AcknowledgeNotice(memory)

    @Test fun originalReceiptEvenWhenVersionHasMoved() {
        val receipt = run(cmd) as CommandReceipt
        assertEquals(receipt, run(cmd))
        val change = memory.committed.getValue(world)
        assertEquals(WorldVersion(1), change.head.version)
        assertEquals(moment.copy(sequence = 1), change.head.moment)
        assertTrue(change.notice.acknowledged)
        assertEquals("90e80169a16088631b5125d1abe0b07d", receipt.eventId.value)
        assertEquals("214fa5cafa3ae34cc621293ddcaf9fa641cbf1d64e792d87c200d94911828528", Digest.hash(change.event.canonicalJson()))
    }

    @Test fun reusedIdChecksPayloadAndActorFirst() {
        run(cmd)
        val reused = Rejected(Rejection.COMMAND_ID_REUSED)
        assertEquals(reused, run(cmd.copy(actor = PersonId("other"))))
        assertEquals(reused, run(cmd.copy(payload = Acknowledge(NoticeId("other")))))
        val another = cmd.copy(commandId = CommandId("another"))
        assertEquals(Rejected(Rejection.WORLD_VERSION_CONFLICT), run(another))
        assertEquals(Rejected(Rejection.ALREADY_ACKNOWLEDGED), run(another.copy(expectedWorldVersion = WorldVersion(1))))
    }

    @Test fun noWriteWhenProtectedBusyOrEnded() {
        val protected = run(cmd.copy(actor = PersonId("other")))
        assertEquals(Rejected(Rejection.NOT_AVAILABLE), protected)
        assertEquals(protected, run(cmd.copy(payload = Acknowledge(NoticeId("unknown")))))
        memory.initial = head.copy(running = true)
        assertEquals(Rejected(Rejection.WORLD_BUSY), run(cmd))
        memory.initial = head.copy(terminal = true)
        assertEquals(Rejected(Rejection.WORLD_ENDED), run(cmd))
        assertTrue(memory.committed.isEmpty())
    }

    @Test fun failuresLeaveOldStateAndRetryIsSafe() {
        memory.fail = true
        assertThrows(IllegalStateException::class.java) { run(cmd) }
        assertTrue(memory.committed.isEmpty())
        memory.fail = false
        assertEquals(WorldVersion(1), (run(cmd) as CommandReceipt).resultingWorldVersion)
    }

    @Test fun identicalKeysAreLocalToWorld() {
        run(cmd)
        val other = WorldId("second")
        run(cmd.copy(worldId = other))
        assertEquals(setOf(world, other), memory.committed.keys)
        assertEquals(other, memory.committed.getValue(other).event.worldId)
    }
}
