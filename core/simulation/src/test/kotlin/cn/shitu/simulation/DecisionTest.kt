package cn.shitu.simulation

import cn.shitu.domain.*
import org.junit.Assert.*
import org.junit.Test

class DecisionTest {
    private val actor = PersonId("a")
    private val head = WorldHead(WorldId("w"), WorldVersion(0),
        SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0), 7uL, RuleVersion(1))
    private val first = DecisionRule(TaskId("one"), actor, 1, "visible", Reply.entries.toSet())
    private val run = MonthRun(head, Notice(NoticeId("n"), actor, "t", "b"), CommandId("c"),
        AdvancePlan.THREE_MONTHS, rules = listOf(first.copy(task = TaskId("two"), priority = 2), first))
    private val paused = run.step().step()
    private val command = paused.pending()!!.command(Reply.VERIFY)
    private val saved = paused.decide(command) as PauseResult.Saved
    private val second = paused.replay(listOf(saved.receipt))

    @Test fun onlyRegisteredAuthorizedTasksStop() {
        assertNull(run.pending())
        assertNull(paused.copy(rules = listOf(first.copy(actor = PersonId("b")))).pending())
        assertEquals(first.task, paused.pending()!!.task)
        assertEquals(paused.pending(), paused.copy(rules = paused.rules.reversed()).pending())
        assertTrue(runCatching { paused.step() }.isFailure)
        assertNotEquals(command.pendingId, paused.copy(command = CommandId("retry")).pending()!!.id)
    }

    @Test fun rejectWrongScopeOrExpiredQuote() {
        for (c in listOf(command.copy(worldId = WorldId("other")), command.copy(actorId = PersonId("b"))))
            assertEquals(PauseResult.Denied(PauseError.NOT_AVAILABLE), paused.decide(c))
        for (c in listOf(command.copy(runId = RunId("old")), command.copy(pendingId = PendingDecisionId("x")),
            command.copy(expectedStagingRevision = 0), command.copy(decisionNonce = "bad")))
            assertEquals(PauseResult.Denied(PauseError.STALE_DECISION), paused.decide(c))
    }

    @Test fun receiptAndCostAreSingleUse() {
        assertEquals(saved, second.decide(command))
        assertEquals(PauseResult.Denied(PauseError.COMMAND_ID_REUSED), second.decide(command.copy(payload = Reply.RECORD)))
        assertEquals(PauseResult.Denied(PauseError.STALE_DECISION), second.decide(command.copy(commandId = CommandId("retry"))))
        val next = second.pending()!!
        assertEquals(TaskId("two"), next.task)
        assertEquals(listOf(Reply.RECORD), next.allowed)
        assertEquals(PauseResult.Denied(PauseError.ACTION_NOT_ALLOWED), second.decide(next.command(Reply.VERIFY)))
    }

    @Test fun replayAtSameCursorOrFailClosed() {
        val last = second.decide(second.pending()!!.command(Reply.RECORD)) as PauseResult.Saved
        val entries = listOf(saved.receipt, last.receipt)
        val done = paused.replay(entries)
        assertEquals(paused.cursor, done.cursor)
        assertEquals(paused.revision + 2, done.revision)
        assertEquals(MonthPhase.NPC_ACTION, done.step().phase)
        assertEquals(done.step(), paused.copy(cursor = 3).replay(entries))
        for (bad in listOf(entries.reversed(), entries.take(1), entries + last.receipt,
            listOf(saved.receipt.copy(cost = 0), last.receipt)))
            assertTrue(runCatching { paused.copy(cursor = 3).replay(bad) }.isFailure)
    }
}
