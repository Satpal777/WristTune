package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import dev.wristtune.ble.WatchService
import dev.wristtune.protocol.Command
import kotlin.math.roundToInt

class VolumePage(host: MainActivity, service: WatchService) : WatchPage(host, service, Screen.VOLUME) {
    private val face = VolumeFace(host)

    init {
        addFace(face)
        face.down.setOnClickListener { service.send(Command.QUIETER) }
        face.up.setOnClickListener { service.send(Command.LOUDER) }
    }

    override fun refresh() {
        face.level(service.music.volume)
        face.down.enabled(allowed(Command.QUIETER))
        face.up.enabled(allowed(Command.LOUDER))
    }
}

private class VolumeFace(context: Context) : WatchFace(context) {
    private val gauge = Tachometer(context).also { addView(it) }
    private val title = line(Color.WHITE, headline).apply {
        text = "Volume"
        isAccessibilityHeading = true
    }
    private val bar = RacingBar(context).also { addView(it) }
    private val percent = line(Color.WHITE, headline).apply {
        textScaleX = 0.88f
        paint.isFakeBoldText = true
    }
    val down = control(Icon.MINUS, "Volume down")
    val up = control(Icon.PLUS, "Volume up")

    override fun arrange() {
        title.place(119, 236, 52, 37)
        bar.box(227, 151, 90, 6)
        percent.place(229, 330, 146, 122)
        down.place(159, 355, 100, 82, 52)
        up.place(295, 355, 100, 82, 52)
    }

    fun level(volume: Double?) {
        percent.caption(volume?.let { "${(it * 100).roundToInt()}%" } ?: "—")
        val ticks = ((volume ?: 0.0) * Tachometer.COUNT).roundToInt()
        if (ticks != gauge.active) {
            gauge.active = ticks
            gauge.invalidate()
        }
    }
}

private class Tachometer(context: Context) : View(context) {
    companion object { const val COUNT = 40 }
    var active = 0
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 8f }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        val scale = width / 454f
        canvas.scale(scale, scale)
        canvas.translate(227f, 227f)
        canvas.rotate(150f)
        for (i in 0 until COUNT) {
            ink.color = if (i < active) red else 0xff43454a.toInt()
            canvas.drawLine(184f, 0f, 210f, 0f, ink)
            canvas.rotate(240f / (COUNT - 1))
        }
        canvas.restore()
    }
}
