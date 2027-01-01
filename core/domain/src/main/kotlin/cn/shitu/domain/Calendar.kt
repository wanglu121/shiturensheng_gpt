package cn.shitu.domain

data class GameDate(val year: Int, val month: Int) : Comparable<GameDate> {
    init { require(year >= 1 && month in 1..12) }
    override fun compareTo(other: GameDate) = compareValuesBy(this, other, GameDate::year, GameDate::month)
}

object GameCalendar {
    private fun index(date: GameDate) = (date.year - 1L) * 12 + date.month - 1

    fun addMonths(date: GameDate, delta: Long): GameDate {
        val i = Math.addExact(index(date), delta)
        require(i in 0 until Int.MAX_VALUE * 12L)
        return GameDate((i / 12).toInt() + 1, (i % 12).toInt() + 1)
    }

    fun monthsBetween(start: GameDate, end: GameDate) = index(end) - index(start)

    // End is exclusive. Only fully elapsed month units count, never a partial current month.
    fun completedMonths(start: GameDate, endExclusive: GameDate): Long {
        require(start <= endExclusive)
        return monthsBetween(start, endExclusive)
    }
}

enum class MonthPhase(val order: Int, val code: String) {
    MONTH_OPEN(0, "MONTH_OPEN"),
    ORG_AND_APPOINTMENT(1, "ORG_AND_APPOINTMENT"),
    MATTER_AND_PROJECT(2, "MATTER_AND_PROJECT"),
    NPC_ACTION(3, "NPC_ACTION"),
    INFORMATION_DELIVERY(4, "INFORMATION_DELIVERY"),
    ASSESSMENT_AND_HOUSEHOLD(5, "ASSESSMENT_AND_HOUSEHOLD"),
    MONTH_CLOSE(6, "MONTH_CLOSE");

    companion object {
        val pipeline = entries.sortedBy { it.order }
        fun fromCode(code: String) = entries.single { it.code == code }
    }
}

data class SimulationMoment(val date: GameDate, val phase: MonthPhase, val sequence: Long) : Comparable<SimulationMoment> {
    init { require(sequence >= 0) }
    override fun compareTo(other: SimulationMoment) =
        compareValuesBy(this, other, { it.date }, { it.phase.order }, { it.sequence })
    fun wire() = "${date.year}:${date.month}:${phase.code}:$sequence"
}
