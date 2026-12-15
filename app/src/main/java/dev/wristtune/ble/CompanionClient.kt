package dev.wristtune.ble

import android.os.Handler
import dev.wristtune.protocol.Frames
import org.json.JSONObject
import java.util.UUID

data class Song(val id: String, val title: String, val artist: String)

/** One request in flight. Replies have IDs so a delayed search can never
 * acknowledge a later Play request, even after a timeout. */
class CompanionClient(private val handler: Handler, private val changed: () -> Unit) {
    private var send: ((String, () -> Unit) -> Unit)? = null
    private val decoder = Frames.Decoder()
    private var requestId: String? = null
    private var operation = ""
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

    internal fun attach(sender: (String, () -> Unit) -> Unit) {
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
        if (busy) return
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
        sender(json.toString()) {
            if (requestId == id) finish("Write failed. Approve the watch in Companion on iPhone.")
        }
    }

    internal fun receive(frame: ByteArray) {
        if (!busy) return
        try {
            val json = JSONObject(decoder.accept(frame) ?: return)
            if (json.getString("id") != requestId) return
            if (!json.getBoolean("ok")) {
                finish(json.getString("error").take(180))
                return
            }
            if (operation == "queue" || operation == "search") {
                val list = json.getJSONArray("items")
                require(list.length() <= 20)
                val songs = List(list.length()) {
                    val item = list.getJSONObject(it)
                    Song(item.getString("id"), item.getString("title"), item.getString("artist"))
                }
                if (operation == "queue") upcoming = songs else results = songs
                finish(if (songs.isNotEmpty()) "" else if (operation == "queue")
                    "Nothing upcoming. Play a song from Search." else "No matches")
            } else {
                upcoming = emptyList()
                finish(if (operation == "play") "Playing" else "Added to Play Next")
            }
        } catch (_: Exception) {
            finish("Invalid reply from Companion")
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
