package dev.wristtune.protocol

import java.util.UUID

// Apple Media Service. IDs are wire values, independent of enum declaration order.
object Ams {
    val SERVICE = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val COMMAND = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val UPDATE = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
    val ATTRIBUTE = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")

    const val PLAYER = 0
    const val QUEUE = 1
    const val TRACK = 2
    val subscriptions = listOf(
        byteArrayOf(0, 0, 1, 2),    // player name, playback info, volume
        byteArrayOf(1, 0, 1, 2, 3), // index, count, shuffle, repeat
        byteArrayOf(2, 0, 1, 2, 3)  // artist, album, title, duration
    )

    fun update(packet: ByteArray): Update? {
        if (packet.size !in 3..512) return null
        val entity = packet[0].toInt()
        val attribute = packet[1].toInt()
        val fields = subscriptions.getOrNull(entity) ?: return null
        if (attribute !in 0 until fields.size - 1) return null
        // A truncated notification can end halfway through a Unicode scalar.
        // decodeToString replaces an incomplete suffix until the full read arrives.
        return Update(entity, attribute, packet[2].toInt() and 1 != 0, packet.decodeToString(3))
    }

    fun commands(bytes: ByteArray): Set<Command> =
        Command.entries.filterTo(mutableSetOf()) { it.id.toByte() in bytes }
}

enum class Command(val id: Int) {
    PLAY(0), PAUSE(1), TOGGLE(2), NEXT(3), PREVIOUS(4), LOUDER(5), QUIETER(6),
    REPEAT(7), SHUFFLE(8), FORWARD(9), BACKWARD(10), LIKE(11), DISLIKE(12), BOOKMARK(13)
}

data class Update(val entity: Int, val attribute: Int, val truncated: Boolean, val value: String) {
    fun selector() = byteArrayOf(entity.toByte(), attribute.toByte())
}

data class Playback(val state: Int, val rate: Double, val seconds: Double, val receivedMs: Long) {
    companion object {
        fun parse(value: String, nowMs: Long): Playback? {
            val parts = value.split(',', limit = 4)
            if (parts.size != 3) return null
            val state = parts[0].toIntOrNull()?.takeIf { it in 0..3 } ?: return null
            val rate = parts[1].finiteNumber() ?: return null
            val elapsed = parts[2].finiteNumber()?.takeIf { it >= 0 } ?: return null
            return Playback(state, rate, elapsed, nowMs)
        }
    }

    fun moving(elapsed: Double, duration: Double?): Boolean {
        if (state == 0 || rate == 0.0) return false
        return if (rate < 0) elapsed > 0 else duration == null || elapsed < duration
    }

    // The phone supplies a snapshot. Use a monotonic clock, including watch sleep.
    fun elapsed(nowMs: Long, duration: Double?): Double {
        val delta = (nowMs - receivedMs).coerceAtLeast(0) / 1000.0
        val estimate = if (state == 0) seconds else seconds + rate * delta
        return estimate.coerceIn(0.0, duration?.takeIf { it > 0 } ?: Double.MAX_VALUE)
    }
}

private val displayControls = Regex("[\\p{Cc}\u2028-\u202E\u2066-\u2069]")

fun String.displayText(limit: Int = 180): String {
    val end = minOf(length, limit)
    val clipped = if (end > 0 && this[end - 1].isHighSurrogate()) end - 1 else end
    return take(clipped).replace(displayControls, " ")
}

private fun String.finiteNumber() = toDoubleOrNull()?.takeIf { it.isFinite() }

class NowPlaying {
    var player = ""
    var playback: Playback? = null
    var volume: Double? = null
    var index: Int? = null
    var count: Int? = null
    var shuffle: Int? = null
    var repeat: Int? = null
    var artist = ""
    var album = ""
    var title = ""
    var duration: Double? = null
    // Null means no command notification yet. An empty list explicitly disables all.
    var supported: Set<Command>? = null

    fun apply(update: Update, nowMs: Long) {
        val value = update.value
        // A cut-off number can still parse as a different, valid number.
        val complete = value.takeUnless { update.truncated }
        when (update.entity) {
            Ams.PLAYER -> when (update.attribute) {
                0 -> player = value.displayText()
                1 -> playback = complete?.let { Playback.parse(it, nowMs) }
                2 -> volume = complete?.finiteNumber()?.takeIf { it in 0.0..1.0 }
            }
            Ams.QUEUE -> {
                val number = complete?.toIntOrNull()?.takeIf { it >= 0 }
                when (update.attribute) {
                    0 -> index = number
                    1 -> count = number
                    2 -> shuffle = number?.takeIf { it <= 2 }
                    3 -> repeat = number?.takeIf { it <= 2 }
                }
            }
            Ams.TRACK -> when (update.attribute) {
                0 -> artist = value.displayText()
                1 -> album = value.displayText()
                2 -> title = value.displayText()
                3 -> duration = complete?.finiteNumber()?.takeIf { it > 0 }
            }
        }
    }
}
