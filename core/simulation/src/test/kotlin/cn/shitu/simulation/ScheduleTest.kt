package cn.shitu.simulation

import cn.shitu.domain.*

import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    private val world = WorldId("w")
    private val date = GameDate(2, 1)
    private val phase = MonthPhase.MONTH_OPEN
    private val start = Checkpoint(world, date, phase, emptyList())
    private fun task(id: String, priority: Int = 0, seq: Long = 0) =
        SimulationTask(world, TaskId(id), id, SimulationMoment(date, phase, seq), priority, OverduePolicy.EXECUTE)

    @Test fun stablePriorityDueIdAndFixedPipeline() {
        val tasks = listOf(task("z", 1), task("c", 0, 3), task("b"), task("a"))
        var cursor = start.copy(pending = tasks)
        val path = mutableListOf<String>()
        while (!cursor.finished) {
            path += cursor.phase.code
            cursor = PhaseQueue.step(cursor, 10) { _, _ -> emptyList() }
        }
        assertEquals(listOf("MONTH_OPEN", "ORG_AND_APPOINTMENT", "MATTER_AND_PROJECT", "NPC_ACTION",
            "INFORMATION_DELIVERY", "ASSESSMENT_AND_HOUSEHOLD", "MONTH_CLOSE"), path)
        assertEquals(listOf("a", "b", "c", "z"), cursor.history.map { it.task.taskId.value })
        val reversed = PhaseQueue.step(start.copy(pending = tasks.reversed()), 8) { _, _ -> emptyList() }
        assertEquals(cursor.history, reversed.history)
        assertThrows(IllegalArgumentException::class.java) { PhaseQueue.step(cursor, 1) { _, _ -> emptyList() } }
    }

    @Test fun samePhaseContinuationAndDeferral() {
        val paused = PhaseQueue.step(start.copy(pending = listOf(task("a"))), 1) { _, _ ->
            listOf(task("next"), task("now").copy(samePhaseEligible = true))
        }
        assertEquals(phase, paused.phase)
        assertEquals(1L, paused.sequence)
        val resumed = PhaseQueue.step(paused, 1) { job, now ->
            assertEquals("now", job.taskId.value)
            assertEquals(2L, now.sequence)
            emptyList()
        }
        assertEquals(MonthPhase.ORG_AND_APPOINTMENT, resumed.phase)
        assertEquals(GameDate(2, 2), resumed.pending.single().dueAt.date)
        assertEquals(2, resumed.history.size)
    }

    @Test fun overduePolicyAndIdentityGuards() {
        val old = SimulationMoment(GameDate(1, 12), MonthPhase.MONTH_CLOSE, 0)
        val tasks = listOf(task("late").copy(dueAt = old), task("cancel").copy(dueAt = old, overdue = OverduePolicy.CANCEL))
        val result = PhaseQueue.step(start.copy(pending = tasks), 2) { t, now ->
            assertEquals("late", t.taskId.value)
            assertEquals(date, now.date)
            emptyList()
        }
        assertEquals(TaskStatus.CANCELLED, result.history.first().status)
        for (bad in listOf(task("a").copy(idempotencyKey = "new"), task("b").copy(idempotencyKey = "a"),
            task("b").copy(worldId = WorldId("other")))) {
            assertThrows(IllegalArgumentException::class.java) {
                PhaseQueue.step(start.copy(pending = listOf(task("a"))), 3) { _, _ -> listOf(bad) }
            }
        }
    }
}
