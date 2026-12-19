package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.wristtune.ble.Song
import dev.wristtune.ble.WatchService

class LibraryPage(host: MainActivity, service: WatchService, screen: Screen) : WatchPage(host, service, screen) {
    private val client = service.client
    private val search = screen == Screen.SEARCH
    private val hint = body.group()
    private val content = body.group()
    private val controls = content.group()
    private val message = content.label(size = 13, tint = muted)
    private val songs = content.group()
    private var displayed: List<Song>? = null
    private var needsQueue = !search
    private var wasBusy: Boolean? = null

    init {
        hint.background = surface(matte, host.dp(16))
        hint.setPadding(host.dp(4), host.dp(6), host.dp(4), host.dp(4))
        hint.label("Companion required", 14, Color.WHITE, true)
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
            // Give the queue the first viewport, with its actions below the list.
            content.bringChildToFront(controls)
            controls.setPadding(0, host.dp(10), 0, 0)
            controls.label("Companion queue", 14, Color.WHITE, true)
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
        if (!search) return addQueueRow(index, song)
        val card = songs.group().apply {
            background = surface(matte, host.dp(16))
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = host.dp(5)
            setPadding(host.dp(3), host.dp(7), host.dp(3), host.dp(5))
        }
        card.label(song.title, 15, Color.WHITE, true)
        if (song.artist.isNotBlank()) card.label(song.artist, 13)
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

    private fun addQueueRow(index: Int, song: Song) {
        val row = songs.group(horizontal = true)
        val first = index == 0
        val gap = host.dp(3)
        if (first) {
            val highlight = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x9ae52e24.toInt(), 0x00e52e24))
            row.background = InsetDrawable(highlight, host.dp(22), gap, 0, gap)
        }
        row.setPadding(0, gap, 0, gap)
        val badge = IndexBadge(host, first).apply {
            text = (index + 1).toString().padStart(2, '0')
            contentDescription = "Track ${index + 1}"
        }
        row.addView(badge, host.dp(44), LayoutParams.WRAP_CONTENT)
        val info = row.group()
        info.setPadding(host.dp(5), 0, gap, 0)
        info.label(song.title, 14, Color.WHITE).apply {
            typeface = italic
            gravity = Gravity.START
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
        }
        if (song.artist.isNotBlank()) info.label(song.artist, 10).apply {
            gravity = Gravity.START
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
        }
        songs.put(View(host).apply { setBackgroundColor(0xff404146.toInt()) }, 1)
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

private class IndexBadge(context: Context, first: Boolean) : TextView(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (first) red else panel }
    private val badge = Path()

    init {
        gravity = Gravity.CENTER
        typeface = headline
        textSize = 16f
        minHeight = context.dp(28)
        setTextColor(Color.WHITE)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val slant = w * 0.21f
        badge.rewind()
        badge.moveTo(slant, 0f)
        badge.lineTo(w.toFloat(), 0f)
        badge.lineTo(w - slant, h.toFloat())
        badge.lineTo(0f, h.toFloat())
        badge.close()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(badge, ink)
        super.onDraw(canvas)
    }
}
