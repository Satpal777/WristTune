package dev.wristtune

import dev.wristtune.protocol.*
import java.util.UUID

private fun amsWireFormat() {
    check(Ams.SERVICE == UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC"))
    check(Ams.COMMAND == UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2"))
    check(Ams.UPDATE == UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102"))
    check(Ams.ATTRIBUTE == UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7"))
    check(Ams.subscriptions.map { it.map(Byte::toInt) } == listOf(
        listOf(0, 0, 1, 2), listOf(1, 0, 1, 2, 3), listOf(2, 0, 1, 2, 3)
    ))
    val commandsById = listOf(
        Command.PLAY, Command.PAUSE, Command.TOGGLE, Command.NEXT, Command.PREVIOUS,
        Command.LOUDER, Command.QUIETER, Command.REPEAT, Command.SHUFFLE, Command.FORWARD,
        Command.BACKWARD, Command.LIKE, Command.DISLIKE, Command.BOOKMARK
    )
    for ((id, command) in commandsById.withIndex()) {
        check(Ams.commands(byteArrayOf(id.toByte())) == setOf(command))
    }
}

private fun ancsWireFormat() {
    val uid = 0xfedcba98.toInt()
    val bytes = byteArrayOf(0, 4, 1, 1, -104, -70, -36, -2)
    val replay = checkNotNull(Ancs.callEvent(bytes))
    check(replay.id == Ancs.ADDED && replay.uid == uid)
    val call = IncomingCall(uid)
    call.flags = replay.flags
    check(!call.allows(Ancs.Action.ANSWER) && !call.allows(Ancs.Action.DECLINE))
    bytes[0] = 1
    for (flags in listOf(8, 16, 31)) {
        bytes[1] = flags.toByte()
        val update = checkNotNull(Ancs.callEvent(bytes))
        check(update.id == Ancs.MODIFIED)
        call.flags = update.flags
        check(call.allows(Ancs.Action.ANSWER) == (flags != 16))
        check(call.allows(Ancs.Action.DECLINE) == (flags != 8))
    }
    bytes[0] = 2
    check(Ancs.callEvent(bytes)?.id == Ancs.REMOVED)
    for (size in 0..7) check(Ancs.callEvent(bytes.copyOf(size)) == null)
    check(Ancs.callEvent(bytes.copyOf(9)) == null)
    bytes[0] = 3
    check(Ancs.callEvent(bytes) == null)
    bytes[0] = 0
    bytes[2] = 2
    check(Ancs.callEvent(bytes) == null)
    check(Ancs.attributes(uid).contentEquals(byteArrayOf(0, -104, -70, -36, -2, 1, 64, 0, 2, 48, 0)))
    check(Ancs.action(uid, Ancs.Action.ANSWER).contentEquals(byteArrayOf(2, -104, -70, -36, -2, 0)))
    check(Ancs.action(uid, Ancs.Action.DECLINE).contentEquals(byteArrayOf(2, -104, -70, -36, -2, 1)))
}

private fun ancsFragments() {
    val decoder = Ancs.Decoder(1)
    val head = byteArrayOf(0, 1, 0, 0, 0, 1)
    val title = "A夢🎧".encodeToByteArray()
    val packet = head + byteArrayOf(8, 0) + title + byteArrayOf(2, 2, 0, 65, 66)
    for (i in 1 until packet.size) {
        check(decoder.accept(packet.copyOf(i)) == null)
        check(decoder.accept(packet.copyOfRange(i, packet.size)) == "A夢🎧")
    }
    check(packet.asList().mapNotNull { decoder.accept(byteArrayOf(it)) } == listOf("A夢🎧"))
    check(decoder.accept(head + byteArrayOf(0, 0, 2, 3, 0, 65, 10, 66)) == "A B")
    check(decoder.accept(head + byteArrayOf(0, 0, 2, 0, 0)) == "")
    val max = head + byteArrayOf(64, 0) + ByteArray(64) { 65 } + byteArrayOf(2, 48, 0) + ByteArray(48)
    check(decoder.accept(max) == "A".repeat(64))
    for (bad in listOf(
        packet.clone().also { it[0] = 1 }, packet.clone().also { it[1] = 2 },
        packet.clone().also { it[5] = 2 }, packet.clone().also { it[16] = 1 },
        head + byteArrayOf(65, 0), head + byteArrayOf(0, -128),
        head + byteArrayOf(0, 0, 2, 49, 0), packet + byteArrayOf(1),
        head + byteArrayOf(1, 0, -1, 2, 0, 0), ByteArray(513)
    )) {
        check(decoder.accept(bad) == null)
        check(decoder.accept(packet) == "A夢🎧")
    }
    check(decoder.accept(head) == null)
    check(decoder.accept(ByteArray(507)) == null)
    check(decoder.accept(packet) == "A夢🎧")
}

private fun initials() {
    check(callerInitials("Alex Morgan") == "AM")
    check(callerInitials("  álvaro  de la Cruz ") == "ÁC")
    check(callerInitials("李") == "李")
    check(callerInitials("🎧 Björk") == "B")
    check(callerInitials("+1 (212) 555-0123") == "")
    check(callerInitials("") == "")
}

private fun playback() {
    check(Playback.parse("1,1.25,12.5", 500) == Playback(1, 1.25, 12.5, 500))
    listOf("", "1,1", "1,1,1,2", "4,1,1", "x,1,2", "0,NaN,2", "2,-2,Infinity", "1,1,-2")
        .forEach { check(Playback.parse(it, 0) == null) }
}

private fun elapsed() {
    val playing = Playback(1, 1.5, 10.0, 1000)
    check(playing.elapsed(2500, null) == 12.25)
    check(playing.elapsed(0, null) == 10.0)
    check(playing.elapsed(9000, 15.0) == 15.0)
    check(playing.copy(state = 0).elapsed(9000, null) == 10.0)
    check(playing.copy(state = 2, rate = -2.0).elapsed(9000, null) == 0.0)
    check(playing.moving(12.0, null))
    check(!playing.moving(15.0, 15.0))
    check(!playing.copy(state = 0).moving(10.0, null))
    check(!playing.copy(rate = 0.0).moving(10.0, null))
    check(!playing.copy(state = 2, rate = -2.0).moving(0.0, 15.0))
}

private fun updates() {
    val title = "गाना • Björk 🎵"
    val data = byteArrayOf(2, 2, 0) + title.encodeToByteArray()
    check(Ams.update(data) == Update(Ams.TRACK, 2, false, title))
    val partial = data.copyOf(data.size - 1).also { it[2] = 3 }
    val parsed = checkNotNull(Ams.update(partial))
    check(parsed.truncated && parsed.value.endsWith('\uFFFD'))
    check(parsed.selector().contentEquals(byteArrayOf(2, 2)))
    check(Ams.update(byteArrayOf(1, 3, 2))?.truncated == false)
    check(Ams.update(byteArrayOf(1, 1, 0))?.value == "")
    check(Ams.update(byteArrayOf(2, 2)) == null)
    check(Ams.update(byteArrayOf(-1, 1, 1)) == null)
    check(Ams.update(byteArrayOf(0, 3, 0)) == null)
    val now = NowPlaying()
    now.apply(Update(0, 1, false, "0,0,30"), 123)
    now.apply(Update(1, 0, false, "4"), 124)
    now.apply(checkNotNull(Ams.update(data)), 125)
    check(now.playback == Playback(0, 0.0, 30.0, 123) && now.index == 4 && now.title == title)
    val cut = checkNotNull(Ams.update(byteArrayOf(0, 1, 1) + "1,1,12".encodeToByteArray()))
    check(cut.selector().contentEquals(byteArrayOf(0, 1)))
    now.apply(cut, 126)
    check(now.playback == null)
    now.apply(cut.copy(truncated = false, value = "1,1,123.5"), 127)
    check(now.playback == Playback(1, 1.0, 123.5, 127))
}

private fun snapshots() {
    val state = NowPlaying()
    val fields = listOf(
        listOf("Music", "1,1,1.5", "0.25"),
        listOf("4", "20", "2", "1"),
        listOf("Artist", "Album", "Title", "240.5")
    )
    for ((entity, values) in fields.withIndex()) {
        for ((key, value) in values.withIndex()) {
            val header = byteArrayOf(entity.toByte(), key.toByte(), 0)
            state.apply(checkNotNull(Ams.update(header + value.encodeToByteArray())), 500)
        }
    }
    check(state.player == "Music" && state.playback?.state == 1 && state.volume == 0.25)
    check(state.index == 4 && state.count == 20 && state.shuffle == 2 && state.repeat == 1)
    check(state.artist == "Artist" && state.album == "Album" && state.title == "Title")
    check(state.duration == 240.5)
    state.apply(Update(0, 2, false, "1.01"), 510)
    state.apply(Update(2, 3, false, "NaN"), 520)
    check(state.volume == null && state.duration == null)
}

private fun commands() {
    check(Ams.commands(byteArrayOf(2, 3, 3, 11, 13, 14, -1)) ==
        setOf(Command.TOGGLE, Command.NEXT, Command.LIKE, Command.BOOKMARK))
    check(Ams.commands(byteArrayOf()).isEmpty())
}

private fun frames() {
    check(Frames.encode("{}", 20).single().contentEquals(byteArrayOf(0, -128, 123, 125)))
    val message = """{"id":7,"q":"${"夢🎧".repeat(900)}"}"""
    val decoder = Frames.Decoder()
    for (limit in listOf(20, 182, 244, 512)) {
        val packets = Frames.encode(message, limit)
        check(packets.all { it.size in 3..limit })
        check(packets.mapNotNull(decoder::accept) == listOf(message))
    }
    // Golden wire example independent of the decoder, including a split UTF-8 scalar.
    val unicode = Frames.encode("A夢", 4)
    check(unicode[0].contentEquals(byteArrayOf(0, 0, 65, -27)))
    check(unicode[1].contentEquals(byteArrayOf(1, -128, -92, -94)))
    val packets = Frames.encode("123456789", 5)
    check(decoder.accept(packets.first()) == null)
    check(runCatching { decoder.accept(packets.last()) }.isFailure)
    check(runCatching { decoder.accept(byteArrayOf(0, -128, -1)) }.isFailure)
    check(runCatching { decoder.accept(byteArrayOf(0, 0)) }.isFailure)
    check(runCatching { Frames.encode("a".repeat(Frames.MAX + 1), 20) }.isFailure)
    check(decoder.accept(packets.first()) == null)
    check(decoder.accept(Frames.encode("{}", 20).single()) == "{}")
}

private fun inputLimits() {
    check(Ams.update(ByteArray(512)) != null)
    check(Ams.update(ByteArray(513)) == null)
    check("a".repeat(179).plus("🎧").displayText() == "a".repeat(179))
    check("A\nB\u202EC".displayText() == "A B C")
    val decoder = Frames.Decoder()
    val split = Frames.encode("{}", 3)
    check(decoder.accept(split.first()) == null)
    check(runCatching { decoder.accept(ByteArray(513)) }.isFailure)
    check(runCatching { decoder.accept(split.last()) }.isFailure)
    val full = "a".repeat(Frames.MAX)
    val packets = Frames.encode(full, 512)
    check(packets.mapNotNull(decoder::accept) == listOf(full))
    packets.last()[1] = 0
    packets.forEach { check(decoder.accept(it) == null) }
    val overflow = byteArrayOf(packets.size.toByte(), -128, 65)
    check(runCatching { decoder.accept(overflow) }.isFailure)
    check(runCatching { decoder.accept(overflow) }.isFailure)
    check(decoder.accept(Frames.encode("{}", 20).single()) == "{}")
}

fun main() {
    listOf(::amsWireFormat, ::ancsWireFormat, ::ancsFragments, ::initials, ::playback, ::elapsed,
        ::updates, ::snapshots, ::commands, ::frames, ::inputLimits).forEach {
        it()
        println("PASS ${it.name}")
    }
}
