package dev.wristtune.ui

import android.graphics.Color
import android.text.InputFilter
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import dev.wristtune.ble.Song
import dev.wristtune.ble.WatchService

class LibraryPage(host: MainActivity, service: WatchService, screen: Screen) : WatchPage(host, service, screen) {
    private val client = service.client
    private val search = screen == Screen.SEARCH
    private val hint = body.group()
    private val content = body.group()
    private val controls = content.group()
    private val message = content.label(size = 13, tint = peach)
    private val songs = content.group()
    private var displayed: List<Song>? = null
    private var needsQueue = !search
    private var wasBusy: Boolean? = null

    init {
        hint.label("Companion required", 14, peach, true)
        hint.label("Open WristTune Companion on your iPhone, then reconnect.", 13)
        hint.link(Screen.SETTINGS)
        if (search) {
            val query = EditText(host).apply {
                setSingleLine()
                this.hint = "Song or artist"
                gravity = Gravity.CENTER
                textSize = 15f
                minHeight = host.dp(48)
                background = surface(panel, host.dp(18))
                setPadding(host.dp(8), 0, host.dp(8), 0)
                setHintTextColor(muted)
                setTextColor(Color.WHITE)
                filters = arrayOf(InputFilter.LengthFilter(100))
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_SEARCH) search(this, "catalog")
                    action == EditorInfo.IME_ACTION_SEARCH
                }
            }
            editor = query
            controls.put(query, gap = 2)
            val sources = controls.group(horizontal = true)
            sources.action("Catalog", true) { search(query, "catalog") }.textSize = 12f
            sources.action("Library") { search(query, "library") }.textSize = 12f
        } else {
            controls.label("Companion queue", 14, peach, true)
            controls.label("View only · Play from Search", 12)
            controls.action("Refresh") { client.request("queue") }
        }
        body.link(Screen.PLAYER)
    }

    private fun search(field: EditText, source: String) {
        val term = field.text.toString().trim()
        if (term.isEmpty()) {
            field.error = "Enter a search"
            return
        }
        host.hideKeyboard()
        client.request("search", query = term, source = source)
        post { showResponse() }
    }

    private fun showResponse() {
        smoothScrollTo(0, content.top + controls.bottom)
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
        val response = if (client.busy || search != client.isQueueRequest) client.message else ""
        message.caption(response)
        message.visibility = if (response.isBlank()) GONE else VISIBLE
        val list = if (search) client.results else client.upcoming
        if (displayed !== list) {
            displayed = list
            songs.removeAllViews()
            list.forEachIndexed { index, song -> addSong(index, song) }
            wasBusy = null
        }
        if (wasBusy != client.busy) {
            wasBusy = client.busy
            controls.enableActions(!client.busy)
            if (search) songs.enableActions(!client.busy)
        }
    }

    private fun addSong(index: Int, song: Song) {
        val card = songs.group().apply {
            background = surface(0xff10181b.toInt(), host.dp(16))
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = host.dp(5)
            setPadding(host.dp(3), host.dp(7), host.dp(3), host.dp(5))
        }
        if (!search) card.label("TRACK ${index + 1}", 11, mint, true).letterSpacing = 0.08f
        card.label(song.title, 15, Color.WHITE, true)
        if (song.artist.isNotBlank()) card.label(song.artist, 13)
        if (search) {
            val row = card.group(horizontal = true)
            row.action("Play", true) { act("play", song) }.apply {
                textSize = 12f
                contentDescription = "Play ${song.title}"
            }
            row.action("Play next") { act("next", song) }.apply {
                textSize = 12f
                contentDescription = "Add ${song.title} to Play Next"
            }
        }
    }

    private fun LinearLayout.enableActions(enabled: Boolean) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is LinearLayout) child.enableActions(enabled)
            else if (child.isClickable || child is EditText) child.enabled(enabled)
        }
    }

    private fun act(op: String, item: Song) {
        client.request(op, song = item.id)
        showResponse()
    }
}
