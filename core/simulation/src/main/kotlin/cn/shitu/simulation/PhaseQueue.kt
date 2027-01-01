package cn.shitu.simulation

import cn.shitu.domain.*

enum class OverduePolicy { EXECUTE, CANCEL }
enum class TaskStatus { SCHEDULED, COMPLETED, CANCELLED }

data class SimulationTask(
    val worldId: WorldId, val taskId: TaskId, val idempotencyKey: String,
    val dueAt: SimulationMoment, val priority: Int, val overdue: OverduePolicy,
    val samePhaseEligible: Boolean = false
) {
    init { require(idempotencyKey.isNotBlank()) }
}

data class TaskOutcome(val task: SimulationTask, val status: TaskStatus, val reason: String? = null)
data class Checkpoint(
    val worldId: WorldId, val date: GameDate, val phase: MonthPhase,
    val pending: List<SimulationTask>, val history: List<TaskOutcome> = emptyList(),
    val sequence: Long = 0, val finished: Boolean = false
)

// One call handles a bounded slice of exactly one phase. No world writes or hidden random draws.
// Callers persist the returned checkpoint and their state delta together; never publish an unfinished month.
object PhaseQueue {
    internal val order = compareBy<SimulationTask>({ it.dueAt.date }, { it.dueAt.phase.order },
        { it.priority }, { it.dueAt.sequence }, { it.taskId.value })

    fun step(
        cursor: Checkpoint, budget: Int,
        execute: (SimulationTask, SimulationMoment) -> List<SimulationTask>
    ): Checkpoint {
        require(!cursor.finished && cursor.sequence >= 0 && budget > 0)
        val keys = mutableSetOf<String>()
        val ids = mutableSetOf<TaskId>()
        fun validate(task: SimulationTask) {
            require(task.worldId == cursor.worldId && keys.add(task.idempotencyKey) && ids.add(task.taskId))
        }
        cursor.history.forEach { validate(it.task) }
        val queue = java.util.PriorityQueue(order)
        cursor.pending.forEach { validate(it); queue.add(it) }
        val history = cursor.history.toMutableList()
        var seq = cursor.sequence
        fun position(task: SimulationTask): Int {
            val month = task.dueAt.date.compareTo(cursor.date)
            return if (month != 0) month else task.dueAt.phase.order.compareTo(cursor.phase.order)
        }
        var remaining = budget
        while (remaining > 0 && queue.isNotEmpty() && position(queue.peek()) <= 0) {
            val task = queue.remove()
            remaining--
            seq = Math.addExact(maxOf(seq, task.dueAt.sequence), 1L)
            if (position(task) < 0 && task.overdue == OverduePolicy.CANCEL) {
                history += TaskOutcome(task, TaskStatus.CANCELLED, "OVERDUE_BY_POLICY")
                continue
            }
            val now = SimulationMoment(cursor.date, cursor.phase, seq)
            for (newTask in execute(task, now)) {
                validate(newTask)
                require(position(newTask) >= 0) { "Cannot schedule into a completed phase" }
                val due = newTask.dueAt
                queue.add(if (position(newTask) == 0 && !newTask.samePhaseEligible) {
                    newTask.copy(dueAt = due.copy(date = GameCalendar.addMonths(due.date, 1)))
                } else newTask)
            }
            history += TaskOutcome(task, TaskStatus.COMPLETED)
        }
        val saved = cursor.copy(sequence = seq, pending = queue.sortedWith(order), history = history)
        if (queue.isNotEmpty() && position(queue.peek()) <= 0) return saved
        val next = MonthPhase.pipeline.firstOrNull { it.order > cursor.phase.order }
        return if (next == null) saved.copy(finished = true) else saved.copy(phase = next, sequence = 0)
    }
}
