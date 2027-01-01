package cn.shitu.simulation

import cn.shitu.domain.*

import org.junit.Assert.*
import org.junit.Test

class RandomTest {
    @Test fun referenceVectorAndResume() {
        val rng = SplitMix64(RandomState(0uL))
        assertEquals(listOf("e220a8397b1dcdaf", "6e789e6aa1b965f4", "06c45d188009454f"),
            List(3) { rng.next().hex64() })
        assertEquals(3L, rng.snapshot.drawIndex)
        val restored = SplitMix64(rng.snapshot)
        assertEquals(rng.next(), restored.next())
    }

    @Test fun sixtyMonthKernelReplayUnaffectedByText() {
        fun replay(noise: Boolean): String {
            val rng = SplitMix64.derive(0uL, "NPC_ACTION", PersonId("甲"), "行为")
            assertEquals("0906b0d959c85056", rng.snapshot.state.hex64())
            val text = SplitMix64.derive(0uL, "CONTENT_VARIATION", PersonId("甲"), "措辞")
            val entries = List(60) { i ->
                val date = GameCalendar.addMonths(GameDate(1, 1), i.toLong())
                if (noise) repeat(i + 1) { text.next() }
                """{"draw":"${rng.next().hex64()}","month":${date.month},"year":${date.year}}"""
            }
            return Digest.hash(entries.joinToString(10.toChar().toString()))
        }
        assertEquals("48d88535f679c0bce29f8497162ed40137751e9955a2eb79574bc2316d088753", replay(false))
        assertEquals(replay(false), replay(true))
    }

    @Test fun rejectionSamplingAndCanonicalCandidates() {
        val values = ArrayDeque(listOf(0uL, 5uL))
        assertEquals(2uL, RandomSource { values.removeFirst() }.below(3uL))
        val list = listOf(Candidate(PersonId("B"), 2), Candidate(PersonId("A"), 1), Candidate(PersonId("C"), 0))
        val rng = RandomSource { 3uL }
        assertEquals(PersonId("A"), rng.choose(list))
        assertEquals(PersonId("A"), rng.choose(list.reversed()))
        assertEquals(PersonId("B"), RandomSource { 2uL }.choose(list))
        assertThrows(IllegalArgumentException::class.java) { rng.choose(listOf(list.last())) }
        assertThrows(IllegalArgumentException::class.java) { rng.choose(list + list.first()) }
        assertThrows(IllegalArgumentException::class.java) { rng.choose(listOf(Candidate(PersonId("X"), -1))) }
    }
}
