package cn.shitu.domain

import org.junit.Assert.*
import org.junit.Test

class CalendarTest {
    @Test fun monthEdges() {
        val december = GameDate(1, 12)
        val january = GameDate(2, 1)
        assertEquals(january, GameCalendar.addMonths(december, 1))
        assertEquals(december, GameCalendar.addMonths(january, -1))
        assertEquals(-1L, GameCalendar.monthsBetween(january, december))
        assertEquals(0L, GameCalendar.completedMonths(january, january))
        assertEquals(12L, GameCalendar.completedMonths(january, GameDate(3, 1)))
    }

    @Test fun rejectInvalidDatesAndOverflow() {
        for ((year, month) in listOf(0 to 1, 1 to 13, 1 to 0)) {
            assertThrows(IllegalArgumentException::class.java) { GameDate(year, month) }
        }
        assertThrows(IllegalArgumentException::class.java) { GameCalendar.addMonths(GameDate(1, 1), -1) }
        assertThrows(IllegalArgumentException::class.java) { GameCalendar.addMonths(GameDate(Int.MAX_VALUE, 12), 1) }
        assertThrows(ArithmeticException::class.java) { WorldVersion(Long.MAX_VALUE).next() }
        assertThrows(IllegalArgumentException::class.java) { PersonId("  ") }
    }
}
