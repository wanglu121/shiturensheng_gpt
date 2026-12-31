package cn.shitu.domain

import java.nio.ByteBuffer
import java.security.MessageDigest

object Digest {
    fun framed(tag: String, vararg fields: String): ByteArray {
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update(tag.encodeToByteArray())
        fields.forEach { field ->
            val bytes = field.encodeToByteArray(throwOnInvalidSequence = true)
            sha.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
            sha.update(bytes)
        }
        return sha.digest()
    }

    fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    fun hash(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()))

    fun stableId(seed: ULong, namespace: String, creator: EntityId, moment: SimulationMoment, localOrdinal: Long): String {
        require(namespace.isNotBlank() && localOrdinal >= 0)
        val bytes = framed("SHITU-ID-V1", seed.hex64(), namespace, creator.value, moment.wire(), localOrdinal.toString())
        return hex(bytes.copyOf(16))
    }
}

fun ULong.hex64() = toString(16).padStart(16, '0')
