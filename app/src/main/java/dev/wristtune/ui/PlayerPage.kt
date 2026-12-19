package dev.wristtune.ui

import android.graphics.Color
import android.os.SystemClock
import android.widget.*
import dev.wristtune.ble.WatchService
import dev.wristtune.protocol.Command
import kotlin.math.roundToInt

class PlayerPage(host: MainActivity, service: WatchService) : WatchPage(host, service, Screen.PLAYER) {
    private val face = PlayerFace(host)
    private var toggle = Command.TOGGLE
    private var lastElapsed = Long.MIN_VALUE
    private var lastDuration = Long.MIN_VALUE
    // Two Long minute counts with seconds and a separator fit in 49 characters.
    private val clockChars = CharArray(49)
    private val clockText = StringBuilder(clockChars.size)
    private val queue = body.label(size = 15, tint = peach, bold = true)
    private val modes = body.group(horizontal = true)
    private val shuffle = modes.modeButton(Icon.SHUFFLE, Command.SHUFFLE)
    private val repeat = modes.modeButton(Icon.REPEAT, Command.REPEAT)
    private val skip = body.group(horizontal = true)
    private val ratings = body.group(horizontal = true)
    private val optional = mapOf(
        Command.BACKWARD to skip.action("−15s") { service.send(Command.BACKWARD) },
        Command.FORWARD to skip.action("+15s") { service.send(Command.FORWARD) },
        Command.LIKE to ratings.action("Like") { service.send(Command.LIKE) },
        Command.DISLIKE to ratings.action("Dislike") { service.send(Command.DISLIKE) }
    )

    init {
        addFace(face)
        face.previous.setOnClickListener { service.send(Command.PREVIOUS) }
        face.play.setOnClickListener { service.send(toggle) }
        face.next.setOnClickListener { service.send(Command.NEXT) }
        face.down.setOnClickListener { service.send(Command.QUIETER) }
        face.up.setOnClickListener { service.send(Command.LOUDER) }
        body.link(Screen.QUEUE)
        body.link(Screen.SEARCH)
        body.link(Screen.SETTINGS)
    }

    private val player = body.label(size = 13, tint = mint, bold = true)
    private val details = body.label(size = 15, tint = Color.WHITE)
    private val artist = body.label(size = 14, tint = peach)
    private val album = body.label(size = 13)

    private fun LinearLayout.modeButton(icon: Icon, command: Command) =
        action("") { service.send(command) }.apply {
            textSize = 12f
            setCompoundDrawablesWithIntrinsicBounds(null, Glyph(icon, host.dp(20), mint), null, null)
        }

    private fun Button.mode(name: String, value: Int?) {
        val mode = when (value) {
            0 -> "Off"
            1 -> "One"
            2 -> "All"
            else -> "—"
        }
        val label = "$name\n$mode"
        if (text == label) return
        text = label
        val on = value != null && value != 0
        setTextColor(if (on) mint else muted)
        background = ripple(surface(if (on) 0xff123c33.toInt() else panel, host.dp(18)))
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
        face.state.caption(when (music.playback?.state) {
            0 -> "PAUSED"
            1 -> "PLAYING"
            2 -> "REWIND"
            3 -> "FAST FWD"
            else -> if (service.active) "WRISTTUNE" else "OFFLINE"
        })
        face.title.caption(music.title.ifBlank { if (service.active) "Now Playing" else "WristTune" })
        face.artist.caption(when {
            !service.active -> "Select an iPhone"
            music.artist.isBlank() && music.playback == null -> current
            else -> music.artist
        })
        face.album.caption(if (service.active) music.album else "Swipe up for Connection")
        player.caption(if (music.player.isBlank()) current else "${music.player} · $current")
        details.caption(music.title)
        artist.caption(music.artist)
        album.caption(music.album)
        queue.caption(music.count?.let { count ->
            music.index?.takeIf { it < count }?.let { "${it + 1} of $count" } ?: "$count in queue"
        } ?: "Queue unknown")
        fun allowed(command: Command) = service.controls && supported?.contains(command) != false
        toggle = when {
            allowed(Command.TOGGLE) -> Command.TOGGLE
            active -> Command.PAUSE
            else -> Command.PLAY
        }
        face.playing(active)
        face.play.enabled(allowed(toggle))
        face.next.enabled(allowed(Command.NEXT))
        face.previous.enabled(allowed(Command.PREVIOUS))
        face.volume.caption(music.volume?.let { "${(it * 100).roundToInt()}%" } ?: "—")
        face.down.enabled(allowed(Command.QUIETER))
        face.up.enabled(allowed(Command.LOUDER))
        shuffle.mode("Shuffle", music.shuffle)
        repeat.mode("Repeat", music.repeat)
        shuffle.enabled(allowed(Command.SHUFFLE))
        repeat.enabled(allowed(Command.REPEAT))
        for ((command, button) in optional) {
            button.visibility = if (supported?.contains(command) == true) VISIBLE else GONE
            button.enabled(allowed(command))
        }
    }

    // Only the clock and ring change between AMS events.
    fun tick(): Boolean {
        if (face.height > 0 && scrollY >= face.bottom) return false
        val duration = service.music.duration
        val playback = service.music.playback
        val elapsed = playback?.elapsed(SystemClock.elapsedRealtime(), duration) ?: -1.0
        face.progress(if (elapsed >= 0 && duration != null) (elapsed / duration).toFloat() else 0f)
        val seconds = elapsed.toLong()
        val total = duration?.toLong() ?: -1L
        if (lastElapsed != seconds || lastDuration != total) {
            lastElapsed = seconds
            lastDuration = total
            clockText.setLength(0)
            stamp(seconds)
            clockText.append(if (seconds >= 6000 || total >= 6000) "/" else " / ")
            stamp(total)
            clockText.getChars(0, clockText.length, clockChars, 0)
            face.time.setText(clockChars, 0, clockText.length)
        }
        return playback?.moving(elapsed, duration) == true
    }

    override fun onScrollChanged(x: Int, y: Int, oldX: Int, oldY: Int) {
        super.onScrollChanged(x, y, oldX, oldY)
        if ((y < face.bottom) != (oldY < face.bottom)) host.updateProgress()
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
