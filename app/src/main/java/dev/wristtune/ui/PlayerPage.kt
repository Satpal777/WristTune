package dev.wristtune.ui

import android.graphics.Color
import android.os.SystemClock
import android.widget.*
import dev.wristtune.R
import dev.wristtune.ble.WatchService
import dev.wristtune.protocol.Command
import kotlin.math.roundToInt

class PlayerPage(host: MainActivity, service: WatchService) : WatchPage(host, service) {
    private val state = body.label(size = 12, tint = mint, bold = true)
    private val title = body.label(size = 19, tint = Color.WHITE, bold = true)
    private val artist = body.label(size = 14)
    private val progress = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        body.put(this, host.dp(7))
    }
    private val time = body.label(size = 12)
    private val transport = body.group(horizontal = true)
    private val previous = transport.icon(R.drawable.ic_previous, "Previous", Command.PREVIOUS)
    private val play = transport.icon(R.drawable.ic_play, "Play", Command.TOGGLE, true)
    private val next = transport.icon(R.drawable.ic_next, "Next", Command.NEXT)
    private var toggle = Command.TOGGLE
    private var lastElapsed = Long.MIN_VALUE
    private var lastDuration = Long.MIN_VALUE
    // Two Long minute counts with seconds and a separator fit in 49 characters.
    private val clockChars = CharArray(49)
    private val clockText = StringBuilder(clockChars.size)
    private val volumeRow = body.group(horizontal = true)
    private val down = volumeRow.action("−") { service.send(Command.QUIETER) }
    private val volume = volumeRow.label(size = 14, tint = Color.WHITE)
    private val up = volumeRow.action("+") { service.send(Command.LOUDER) }
    private val album = body.label()
    private val queue = body.label(size = 13, tint = peach)
    private val modes = body.group(horizontal = true)
    private val shuffle = modes.action("") { service.send(Command.SHUFFLE) }
    private val repeat = modes.action("") { service.send(Command.REPEAT) }
    private val skip = body.group(horizontal = true)
    private val ratings = body.group(horizontal = true)
    private val optional = mapOf(
        Command.BACKWARD to skip.action("−15s") { service.send(Command.BACKWARD) },
        Command.FORWARD to skip.action("+15s") { service.send(Command.FORWARD) },
        Command.LIKE to ratings.action("Like") { service.send(Command.LIKE) },
        Command.DISLIKE to ratings.action("Dislike") { service.send(Command.DISLIKE) }
    )

    init {
        play.setOnClickListener { service.send(toggle) }
        down.contentDescription = "Volume down"
        up.contentDescription = "Volume up"
        down.textSize = 21f
        up.textSize = 21f
        body.action("Up Next") { host.show(Screen.QUEUE) }
        body.action("Search") { host.show(Screen.SEARCH) }
        body.action("Connection") { host.show(Screen.SETTINGS) }
    }

    private fun LinearLayout.icon(resource: Int, description: String, command: Command,
                                  primary: Boolean = false) = ImageButton(host).also {
        it.contentDescription = description
        it.setImageResource(resource)
        it.setColorFilter(if (primary) Color.BLACK else Color.WHITE)
        it.background = pill(primary)
        it.setOnClickListener { service.send(command) }
        put(it, host.dp(46), gap = 2)
    }

    override fun refresh() {
        val music = service.music
        val supported = music.supported
        val active = music.playback?.state?.let { it != 0 } == true
        val current = when (music.playback?.state) {
            0 -> "Paused"
            1 -> "Playing"
            2 -> "Rewinding"
            3 -> "Fast forward"
            else -> service.status
        }
        state.text = listOf(music.player, current).filter { it.isNotEmpty() }.joinToString(" · ")
        title.text = music.title.ifBlank { if (service.active) "Now Playing" else "WristTune" }
        artist.text = music.artist.ifBlank { if (!service.active) "Select an iPhone in Connection" else "—" }
        album.text = music.album
        album.visibility = if (music.album.isBlank()) GONE else VISIBLE
        queue.text = music.count?.let { count ->
            music.index?.takeIf { it < count }?.let { "${it + 1} of $count" } ?: "$count in queue"
        } ?: "Queue unknown"
        fun allowed(command: Command) = service.controls && supported?.contains(command) != false
        toggle = when {
            allowed(Command.TOGGLE) -> Command.TOGGLE
            active -> Command.PAUSE
            else -> Command.PLAY
        }
        play.setImageResource(if (active) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (active) "Pause" else "Play"
        play.enabled(allowed(toggle))
        next.enabled(allowed(Command.NEXT))
        previous.enabled(allowed(Command.PREVIOUS))
        volume.text = music.volume?.let { "${(it * 100).roundToInt()}%" } ?: "—"
        down.enabled(allowed(Command.QUIETER))
        up.enabled(allowed(Command.LOUDER))
        fun mode(n: Int?) = when (n) { 0 -> "Off"; 1 -> "One"; 2 -> "All"; else -> "—" }
        shuffle.text = "Shuffle\n${mode(music.shuffle)}"
        repeat.text = "Repeat\n${mode(music.repeat)}"
        shuffle.enabled(allowed(Command.SHUFFLE))
        repeat.enabled(allowed(Command.REPEAT))
        for ((command, button) in optional) {
            button.visibility = if (supported?.contains(command) == true) VISIBLE else GONE
            button.enabled(allowed(command))
        }
    }

    // Only the time label and progress bar change between AMS events.
    fun tick(): Boolean {
        val duration = service.music.duration
        val playback = service.music.playback
        val elapsed = playback?.elapsed(SystemClock.elapsedRealtime(), duration) ?: -1.0
        progress.progress = if (elapsed >= 0 && duration != null)
            (elapsed / duration * progress.max).toInt() else 0
        val seconds = elapsed.toLong()
        val total = duration?.toLong() ?: -1L
        if (lastElapsed != seconds || lastDuration != total) {
            lastElapsed = seconds
            lastDuration = total
            clockText.setLength(0)
            stamp(seconds)
            clockText.append("   /   ")
            stamp(total)
            clockText.getChars(0, clockText.length, clockChars, 0)
            time.setText(clockChars, 0, clockText.length)
        }
        return playback?.moving(elapsed, duration) == true
    }

    private fun stamp(seconds: Long) {
        if (seconds < 0) clockText.append("–:––")
        else {
            clockText.append(seconds / 60).append(':')
            if (seconds % 60 < 10) clockText.append('0')
            clockText.append(seconds % 60)
        }
    }
}
