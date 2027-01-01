package cn.shitu.simulation

import cn.shitu.domain.*
import org.junit.Assert.*
import org.junit.Test

class MonthRunTest {
    private val head = WorldHead(WorldId("w"), WorldVersion(0),
        SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0), 0uL, RuleVersion(1))
    private val notice = Notice(NoticeId("n"), PersonId("a"), "Title", "Body")
    private val initial = MonthRun(head, notice, CommandId("p"), AdvancePlan.ONE_MONTH)

    private fun finish(run: MonthRun): MonthRun {
        var current = run
        while (current.phase != null) current = current.step()
        return current
    }

    @Test fun recoverEveryBoundaryWithoutRepublishingOrSkipping() {
        val expected = finish(initial)
        var run = initial
        for (phase in MonthPhase.pipeline) {
            assertEquals(phase, run.phase)
            assertThrows(IllegalStateException::class.java) { run.summary() }
            assertEquals(expected, finish(initial.copy(cursor = run.cursor)))
            assertEquals(head, run.base)
            run = run.step()
        }
        assertEquals(GameDate(2, 1), run.date)
        assertEquals(WorldVersion(1), run.target)
        assertEquals(7, run.cursor)
        assertEquals("51bfa5793e07321b895d8713362a139984f96f08cd55dc6b878d1a5a5c98fc1e", Digest.hash(run.summary().canonicalJson()))
        assertThrows(IllegalStateException::class.java) { run.step() }
    }

    @Test fun checkpointBindsVersionActorAndNoticeButNotProse() {
        val original = initial.checkpointHash()
        for (other in listOf(initial.step(), initial.copy(base = head.copy(version = WorldVersion(1))),
            initial.copy(base = head.copy(worldId = WorldId("b"))), initial.copy(plan = AdvancePlan.THREE_MONTHS),
            initial.copy(notice = notice.copy(acknowledged = true)), initial.copy(command = CommandId("q")),
            initial.copy(notice = notice.copy(recipient = PersonId("other"))))) {
            assertNotEquals(original, other.checkpointHash())
        }
        assertEquals(original, initial.copy(notice = notice.copy(title = "New")).checkpointHash())
    }

    @Test fun eachPlanPublishesOneVersionPerWholeMonth() {
        for ((plan, count) in AdvancePlan.entries.zip(listOf(1, 3, 12, 1))) {
            var current: MonthRun? = initial.copy(plan = plan)
            val ids = mutableSetOf<EventId>()
            repeat(count) { i ->
                val closed = finish(checkNotNull(current))
                assertEquals(i + 1L, closed.target.value)
                assertEquals(GameDate(2, i + 1), closed.date)
                assertTrue(ids.add(closed.summary().eventId))
                assertEquals(count - i - 1, closed.remaining)
                current = closed.following()
            }
            assertNull(current)
        }
    }

    @Test fun rejectInvalidCursorsAndTerminalOrOverflowingHeads() {
        assertThrows(IllegalArgumentException::class.java) { initial.copy(cursor = 8) }
        assertThrows(IllegalArgumentException::class.java) { initial.copy(ordinal = 1) }
        assertThrows(IllegalArgumentException::class.java) { initial.copy(base = head.copy(terminal = true)) }
        assertThrows(ArithmeticException::class.java) { initial.copy(base = head.copy(version = WorldVersion(Long.MAX_VALUE))) }
    }
}
