package dev.wristtune.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.charset.CharacterCodingException
import java.util.UUID

object Ancs {
    val SERVICE = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    val NOTIFICATION_SOURCE = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    val CONTROL_POINT = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    val DATA_SOURCE = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")

    const val ADDED = 0
    const val MODIFIED = 1
    const val REMOVED = 2
    private const val TITLE_MAX = 64
    private const val SUBTITLE_MAX = 48

    enum class Action(val id: Byte, val flag: Int) {
        ANSWER(0, 1 shl 3), DECLINE(1, 1 shl 4)
    }

    // UIDs are opaque. Keep all 32 bits, including the sign bit.
    class Event(val id: Int, val flags: Int, val uid: Int)

    fun callEvent(bytes: ByteArray): Event? {
        if (bytes.size != 8 || bytes[2].toInt() != 1) return null
        val id = bytes[0].toInt()
        if (id !in ADDED..REMOVED) return null
        return Event(id, bytes[1].toInt() and 255, ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).getInt(4))
    }

    fun attributes(uid: Int): ByteArray = ByteBuffer.allocate(11).order(LITTLE_ENDIAN)
        .put(0).putInt(uid).put(1).putShort(TITLE_MAX.toShort())
        .put(2).putShort(SUBTITLE_MAX.toShort()).array()

    fun action(uid: Int, action: Action): ByteArray = ByteBuffer.allocate(6).order(LITTLE_ENDIAN)
        .put(2).putInt(uid).put(action.id).array()

    /** The two requested tuples fit in 123 bytes even at their maximum lengths.
     * Only the first fragment has a command/UID. Decode after both tuples arrive. */
    class Decoder(val uid: Int) {
        private val buffer = ByteBuffer.allocate(5 + 6 + TITLE_MAX + SUBTITLE_MAX).order(LITTLE_ENDIAN)

        private fun discard(): String? {
            buffer.clear()
            return null
        }

        fun accept(bytes: ByteArray): String? {
            if (bytes.isEmpty() || bytes.size > buffer.remaining()) return discard()
            buffer.put(bytes)
            val size = buffer.position()
            if (buffer[0].toInt() != 0) return discard()
            if (size < 5) return null
            if (buffer.getInt(1) != uid) return discard()
            if (size < 8) return null
            val titleSize = buffer.getShort(6).toInt()
            if (buffer[5].toInt() != 1 || titleSize !in 0..TITLE_MAX) return discard()
            val second = 8 + titleSize
            if (size < second + 3) return null
            val subtitleSize = buffer.getShort(second + 1).toInt()
            if (buffer[second].toInt() != 2 || subtitleSize !in 0..SUBTITLE_MAX) return discard()
            val end = second + 3 + subtitleSize
            if (size > end) return discard()
            if (size < end) return null
            buffer.clear()
            return try {
                val data = buffer.array()
                val title = data.decodeToString(8, second, throwOnInvalidSequence = true)
                val subtitle = data.decodeToString(second + 3, end, throwOnInvalidSequence = true)
                title.displayText().trim().ifEmpty { subtitle.displayText().trim() }
            } catch (_: CharacterCodingException) {
                null
            }
        }
    }
}

class IncomingCall(val uid: Int) {
    var flags = 0
    var caller = ""
    fun allows(action: Ancs.Action) = flags and action.flag != 0
}

fun callerInitials(name: String): String {
    var first = -1
    var last = -1
    var start = true
    var i = 0
    while (i < name.length) {
        val ch = name.codePointAt(i)
        if (start && Character.isLetter(ch)) {
            if (first < 0) first = ch else last = ch
            start = false
        } else if (Character.isWhitespace(ch)) start = true
        i += Character.charCount(ch)
    }
    return buildString {
        if (first >= 0) appendCodePoint(Character.toUpperCase(first))
        if (last >= 0) appendCodePoint(Character.toUpperCase(last))
    }
}
