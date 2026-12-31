package cn.shitu.simulation

import cn.shitu.domain.*

import java.nio.ByteBuffer

data class RandomState(val state: ULong, val drawIndex: Long = 0) {
    init { require(drawIndex >= 0) }
}

fun interface RandomSource { fun next(): ULong }

class SplitMix64(initial: RandomState) : RandomSource {
    var snapshot = initial
        private set

    override fun next(): ULong {
        val state = snapshot.state + 0x9E3779B97F4A7C15uL
        snapshot = RandomState(state, Math.addExact(snapshot.drawIndex, 1L))
        var z = state
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return z xor (z shr 31)
    }

    companion object {
        fun derive(seed: ULong, subsystem: String, entity: EntityId, purpose: String): SplitMix64 {
            require(subsystem.isNotBlank() && purpose.isNotBlank())
            val digest = Digest.framed("SHITU-RNG-V1", seed.hex64(), "1", subsystem, entity.value, purpose)
            return SplitMix64(RandomState(ByteBuffer.wrap(digest).long.toULong()))
        }
    }
}

fun RandomSource.below(bound: ULong): ULong {
    require(bound > 0uL)
    val threshold = (0uL - bound) % bound
    while (true) {
        val draw = next()
        if (draw >= threshold) return draw % bound
    }
}

data class Candidate<T : EntityId>(val id: T, val weight: Long)

fun <T : EntityId> RandomSource.choose(candidates: List<Candidate<T>>): T {
    val sorted = candidates.sortedBy { it.id.value }
    require(sorted.distinctBy { it.id }.size == sorted.size)
    val total = sorted.fold(0L) { acc, item ->
        require(item.weight >= 0)
        Math.addExact(acc, item.weight)
    }
    var slot = below(total.toULong()).toLong()
    for ((id, weight) in sorted) {
        if (slot < weight) return id
        slot -= weight
    }
    error("Weight invariant failed")
}
