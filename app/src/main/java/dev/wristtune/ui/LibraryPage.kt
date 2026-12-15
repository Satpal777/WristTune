package dev.wristtune.ui

import android.graphics.Color
import android.text.InputFilter
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import dev.wristtune.ble.Song
import dev.wristtune.ble.WatchService

class LibraryPage(host: MainActivity, service: WatchService, screen: Screen) : WatchPage(host, service) {
    private val client = service.client
    private val search = screen == Screen.SEARCH
    init {
        body.label(if (search) "Search" else "Up Next", 20, Color.WHITE, true)
    }

    private val hint = body.group()
    private val content = body.group()
    private val query = EditText(host)
    private val controls = content.group()
    private val message = content.label(size = 13, tint = peach)
    private val songs = content.group()
    private var displayed: List<Song>? = null
    private var needsQueue = !search

    init {
        hint.label("Install WristTune Companion on iPhone, open it and reconnect.")
        hint.action("Connection", true) { host.show(Screen.SETTINGS) }
        if (search) {
            query.setSingleLine()
            query.hint = "Song or artist"
            query.textSize = 15f
            query.filters = arrayOf(InputFilter.LengthFilter(100))
            query.imeOptions = EditorInfo.IME_ACTION_SEARCH
            query.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) search("catalog")
                action == EditorInfo.IME_ACTION_SEARCH
            }
            controls.put(query)
            controls.action("Catalog", true) { search("catalog") }
            controls.action("My Library") { search("library") }
        } else {
            controls.label("Companion queue · View only")
            controls.label("Use Search to play a song.", 13)
            controls.action("Refresh") { client.request("queue") }
        }
        back()
    }

    private fun search(source: String) {
        val term = query.text.toString().trim()
        if (term.isEmpty()) {
            query.error = "Enter a search"
            return
        }
        host.hideKeyboard()
        client.request("search", query = term, source = source)
        post { smoothScrollTo(0, content.top + message.top - host.dp(60)) }
    }

    override fun refresh() {
        hint.visibility = if (client.connected) GONE else VISIBLE
        content.visibility = if (client.connected) VISIBLE else GONE
        if (!client.connected) {
            needsQueue = !search
            return
        }
        if (needsQueue && !client.busy) {
            needsQueue = false
            client.request("queue")
        }
        message.text = if (client.busy || search != client.isQueueRequest) client.message else ""
        for (i in 0 until controls.childCount) controls.getChildAt(i).enabled(!client.busy)
        val list = if (search) client.results else client.upcoming
        if (displayed != list) {
            displayed = list
            songs.removeAllViews()
            for ((index, item) in list.withIndex()) {
                val prefix = if (search) "" else "${index + 1}. "
                songs.label(prefix + item.title, 15, Color.WHITE, true)
                songs.label(item.artist, 13)
                if (search) {
                    val row = songs.group(horizontal = true)
                    row.action("Play") { act("play", item) }
                    row.action("Play next") { act("next", item) }.contentDescription = "Add to Play Next"
                }
            }
        }
        if (search) {
            for (i in 0 until songs.childCount) {
                val row = songs.getChildAt(i) as? android.widget.LinearLayout ?: continue
                for (j in 0 until row.childCount) row.getChildAt(j).enabled(!client.busy)
            }
        }
    }

    private fun act(op: String, item: Song) {
        client.request(op, song = item.id)
        smoothScrollTo(0, content.top + message.top - host.dp(60))
    }
}
