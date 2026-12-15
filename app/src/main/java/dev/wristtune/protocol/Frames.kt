package dev.wristtune.protocol

import java.io.ByteArrayOutputStream
import java.util.UUID

/** A single ordered message at a time in each direction. See ios/WristTune/Frames.swift. */
object Frames {
    val SERVICE = UUID.fromString("d6897f21-c8f6-47ce-94db-c586c72f1e47")
    val REQUEST = UUID.fromString("d6897f22-c8f6-47ce-94db-c586c72f1e47")
    val RESPONSE = UUID.fromString("d6897f23-c8f6-47ce-94db-c586c72f1e47")
    const val MAX = 16 * 1024

    // maxValue excludes ATT's three bytes for opcode + handle. The high bit of
    // our little-endian sequence number marks the final fragment.
    fun encode(json: String, maxValue: Int): List<ByteArray> {
        val bytes = json.encodeToByteArray()
        require(bytes.size in 1..MAX && maxValue in 3..512)
        val capacity = maxValue - 2
        return (bytes.indices step capacity).mapIndexed { sequence, offset ->
            val end = minOf(bytes.size, offset + capacity)
            val header = sequence or if (end == bytes.size) 0x8000 else 0
            byteArrayOf(header.toByte(), (header shr 8).toByte()) + bytes.copyOfRange(offset, end)
        }
    }

    class Decoder {
        private val data = ByteArrayOutputStream()
        private var expected = 0

        fun reset() {
            data.reset()
            expected = 0
        }

        /** null = incomplete. A malformed message fails closed until sequence 0. */
        fun accept(frame: ByteArray): String? {
            try {
                require(frame.size in 3..512)
                val sequence = (frame[0].toInt() and 255) or ((frame[1].toInt() and 127) shl 8)
                if (sequence == 0) reset()
                require(sequence == expected && data.size() + frame.size - 2 <= MAX)
                data.write(frame, 2, frame.size - 2)
                expected++
                if (frame[1] >= 0) return null
                val bytes = data.toByteArray()
                reset()
                return bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (error: Exception) {
                reset()
                throw error
            }
        }
    }
}
