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
        val toggle = when {
            allowed(Command.TOGGLE) -> Command.TOGGLE
            active -> Command.PAUSE
            else -> Command.PLAY
        }
        play.setImageResource(if (active) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (active) "Pause" else "Play"
        play.setOnClickListener { service.send(toggle) }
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
        tick()
    }

    override fun tick() {
        val duration = service.music.duration
        val elapsed = service.music.playback?.elapsed(SystemClock.elapsedRealtime(), duration)
        progress.progress = if (elapsed != null && duration != null)
            (elapsed / duration * progress.max).toInt() else 0
        time.text = "${stamp(elapsed)}   /   ${stamp(duration)}"
    }

    private fun stamp(value: Double?): String {
        val seconds = value?.toLong() ?: return "–:––"
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }
}
