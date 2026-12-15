package dev.wristtune.ble

import android.os.Handler
import android.util.JsonReader
import android.util.JsonToken
import dev.wristtune.protocol.Frames
import dev.wristtune.protocol.displayText
import org.json.JSONObject
import java.io.StringReader
import java.util.UUID
import java.util.concurrent.Executor

data class Song(val id: String, val title: String, val artist: String)

private data class Reply(val id: String, val error: String?, val songs: List<Song>?)

// Consume only the v1 schema. No recursive descent or skipping unknown subtrees:
// the deepest allowed value is a string in an item in the items array.
private fun JsonReader.string(): String {
    require(peek() == JsonToken.STRING)
    return nextString()
}

private fun JsonReader.songs(): List<Song> {
    val items = mutableListOf<Song>()
    beginArray()
    while (hasNext()) {
        require(items.size < 20)
        beginObject()
        var id: String? = null
        var title: String? = null
        var artist: String? = null
        while (hasNext()) {
            when (nextName()) {
                "id" -> id = string().also { require(id == null && it.length in 1..256) }
                "title" -> title = string().displayText().also { require(title == null) }
                "artist" -> artist = string().displayText().also { require(artist == null) }
                else -> error("Unknown item field")
            }
        }
        endObject()
        items.add(Song(requireNotNull(id), requireNotNull(title), requireNotNull(artist)))
    }
    endArray()
    return items
}

private fun parseReply(text: String): Reply = JsonReader(StringReader(text)).use { reader ->
    var id: String? = null
    var ok: Boolean? = null
    var message: String? = null
    var items: List<Song>? = null
    reader.beginObject()
    while (reader.hasNext()) {
        when (reader.nextName()) {
            "id" -> id = reader.string().also { require(id == null && it.length == 36) }
            "ok" -> {
                require(ok == null && reader.peek() == JsonToken.BOOLEAN)
                ok = reader.nextBoolean()
            }
            "error" -> message = reader.string().displayText().also { require(message == null) }
            "items" -> {
                require(items == null)
                items = reader.songs()
            }
            else -> error("Unknown reply field")
        }
    }
    reader.endObject()
    require(reader.peek() == JsonToken.END_DOCUMENT && ok == (message == null))
    Reply(requireNotNull(id), message, items)
}

/** One request in flight. A delayed reply cannot acknowledge a later request. */
class CompanionClient(private val handler: Handler, private val worker: Executor, private val changed: () -> Unit) {
    private var send: ((String, () -> Boolean, () -> Unit) -> Unit)? = null
    private val decoder = Frames.Decoder()
    private var requestId: String? = null
    private var operation = ""
    private var parsing = 0
    private val timeout = Runnable { finish("No reply. Open Companion and approve this watch.") }

    val connected get() = send != null
    val isQueueRequest get() = operation == "queue"
    val busy get() = requestId != null
    var results = emptyList<Song>()
        private set
    var upcoming = emptyList<Song>()
        private set
    var message = ""
        private set

    internal fun attach(sender: (String, () -> Boolean, () -> Unit) -> Unit) {
        send = sender
        changed()
    }

    internal fun detach() {
        send = null
        results = emptyList()
        upcoming = emptyList()
        finish("")
    }

    fun request(op: String, query: String? = null, source: String? = null, song: String? = null) {
        val sender = send ?: return
        if (busy || (query?.length ?: 0) > 100 || (song?.length ?: 0) > 256) return
        val id = UUID.randomUUID().toString()
        val json = JSONObject().put("id", id).put("op", op)
            .put("q", query).put("source", source).put("song", song)
        requestId = id
        operation = op
        if (op == "search") results = emptyList()
        if (op == "queue") upcoming = emptyList()
        message = when (op) {
            "search" -> "Searching…"
            "queue" -> "Loading queue…"
            else -> "Sending…"
        }
        changed()
        handler.postDelayed(timeout, 30_000)
        sender(json.toString(), { requestId == id }) {
            if (requestId == id) finish("Write failed. Approve the watch in Companion on iPhone.")
        }
    }

    internal fun receive(frame: ByteArray) {
        val id = requestId ?: return
        val text = try {
            decoder.accept(frame) ?: return
        } catch (_: Exception) {
            return finish("Invalid frame from Companion")
        }
        // Allow a delayed reply followed by the current one, without unbounded worker backlog.
        if (parsing >= 2) return finish("Too many replies from Companion")
        parsing++
        worker.execute {
            val reply = try { parseReply(text) } catch (_: Exception) { null }
            handler.post {
                parsing--
                if (requestId == id) applyReply(reply)
            }
        }
    }

    private fun applyReply(reply: Reply?) {
        if (reply == null) return finish("Invalid reply from Companion")
        if (reply.id != requestId) return
        if (reply.error != null) return finish(reply.error)
        if (operation == "queue" || operation == "search") {
            val songs = reply.songs ?: return finish("Missing items from Companion")
            if (isQueueRequest) upcoming = songs else results = songs
            finish(if (songs.isNotEmpty()) "" else if (isQueueRequest)
                "Nothing upcoming. Play a song from Search." else "No matches")
        } else {
            upcoming = emptyList()
            finish(if (operation == "play") "Playing" else "Added to Play Next")
        }
    }

    private fun finish(text: String) {
        handler.removeCallbacks(timeout)
        decoder.reset()
        requestId = null
        message = text
        changed()
    }
}
