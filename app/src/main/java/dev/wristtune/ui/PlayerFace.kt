package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class PlayerFace(context: Context) : WatchFace(context) {
    private val ring = ProgressRing(context).also { addView(it) }
    val clock = line(Color.WHITE)
    private val art = CircuitArt(context).also { addView(it) }
    val title = line(Color.WHITE, headline).apply { paint.isFakeBoldText = true }
    val artist = line(muted)
    val previous = control(Icon.PREVIOUS, "Previous")
    val play = control(Icon.PLAY, "Play")
    val next = control(Icon.NEXT, "Next")
    val time = line(Color.WHITE).apply { fontFeatureSettings = "tnum" }
    private val playIcon = play.drawable
    private val pauseIcon = Glyph(Icon.PAUSE, 24, Color.WHITE)

    override fun arrange() {
        clock.place(38, 148, 32, 24)
        art.box(227, 139, 176, 160)
        title.place(244, 376, 48, 39)
        artist.place(280, 350, 34, 27)
        previous.place(124, 342, 96, 68, 39)
        play.place(227, 342, 102, 92, 50, red)
        next.place(330, 342, 96, 68, 39)
        time.place(406, 154, 30, 22)
    }

    fun playing(active: Boolean) {
        val icon = if (active) pauseIcon else playIcon
        if (icon !== play.drawable) {
            play.setImageDrawable(icon)
            play.contentDescription = if (active) "Pause" else "Play"
        }
    }

    fun progress(fraction: Float) {
        if (fraction == ring.fraction) return
        ring.fraction = fraction
        ring.invalidate()
    }
}

private class ProgressRing(context: Context) : View(context) {
    var fraction = 0f
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width / 454f
        canvas.save()
        canvas.scale(scale, scale)
        ink.color = 0xff47494e.toInt()
        canvas.drawCircle(227f, 227f, 217f, ink)
        if (fraction > 0f) {
            ink.color = red
            canvas.drawArc(10f, 10f, 444f, 444f, 90f, 360f * fraction, false, ink)
        }
        canvas.restore()
    }
}
