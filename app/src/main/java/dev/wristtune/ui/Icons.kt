package dev.wristtune.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

enum class Icon {
    PLAY, PAUSE, PREVIOUS, NEXT, MINUS, PLUS, VOLUME, SHUFFLE, REPEAT, LIST, SEARCH, BLUETOOTH,
    PHONE, HANG_UP, DISMISS
}

/** Paths use a 24-unit grid. Build once so drawing a button only scales its path. */
class Glyph(icon: Icon, private val size: Int, tint: Int) : Drawable() {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val path = Path().apply {
        when (icon) {
            Icon.PHONE -> {
                ink.style = Paint.Style.FILL
                moveTo(3f, 4f)
                quadTo(6f, 1f, 7.3f, 3f)
                lineTo(9.4f, 6.6f)
                quadTo(10f, 7.6f, 9f, 8.6f)
                lineTo(7.6f, 10f)
                quadTo(10f, 14f, 14f, 16.4f)
                lineTo(15.4f, 15f)
                quadTo(16.4f, 14f, 17.4f, 14.6f)
                lineTo(21f, 16.7f)
                quadTo(23f, 18f, 20f, 21f)
                cubicTo(16f, 25f, -1f, 8f, 3f, 4f)
                close()
            }
            Icon.HANG_UP -> {
                ink.style = Paint.Style.FILL
                moveTo(1f, 12f)
                cubicTo(4f, 6f, 20f, 6f, 23f, 12f)
                quadTo(23.5f, 13f, 22f, 15.5f)
                quadTo(21.5f, 16.5f, 20f, 16f)
                lineTo(17f, 15f)
                quadTo(16f, 14.7f, 16f, 13.5f)
                lineTo(16f, 12f)
                quadTo(12f, 10.6f, 8f, 12f)
                lineTo(8f, 13.5f)
                quadTo(8f, 14.7f, 7f, 15f)
                lineTo(4f, 16f)
                quadTo(2.5f, 16.5f, 2f, 15.5f)
                quadTo(0.5f, 13f, 1f, 12f)
                close()
            }
            Icon.DISMISS -> {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(6f, 18f)
                lineTo(18f, 6f)
            }
            Icon.PLAY -> {
                ink.style = Paint.Style.FILL_AND_STROKE
                moveTo(7f, 4.5f)
                lineTo(19f, 12f)
                lineTo(7f, 19.5f)
                close()
            }
            Icon.PAUSE -> {
                ink.style = Paint.Style.FILL
                addRoundRect(5f, 3f, 10f, 21f, 1.5f, 1.5f, Path.Direction.CW)
                addRoundRect(14f, 3f, 19f, 21f, 1.5f, 1.5f, Path.Direction.CW)
            }
            Icon.PREVIOUS, Icon.NEXT -> {
                val left = if (icon == Icon.NEXT) 5f else 19f
                val right = 24f - left
                ink.style = Paint.Style.FILL_AND_STROKE
                moveTo(left, 5f)
                lineTo((12f + right) / 2, 12f)
                lineTo(left, 19f)
                close()
                moveTo(right, 5f)
                lineTo(right, 19f)
            }
            Icon.MINUS, Icon.PLUS -> {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
                if (icon == Icon.PLUS) {
                    moveTo(12f, 5f)
                    lineTo(12f, 19f)
                }
            }
            Icon.VOLUME -> {
                moveTo(3f, 9f)
                lineTo(7f, 9f)
                lineTo(12f, 5f)
                lineTo(12f, 19f)
                lineTo(7f, 15f)
                lineTo(3f, 15f)
                close()
                arcTo(8f, 7f, 17f, 17f, -40f, 80f, true)
                arcTo(3f, 3f, 21f, 21f, -40f, 80f, true)
            }
            Icon.SHUFFLE -> {
                moveTo(3f, 6f)
                cubicTo(12f, 6f, 12f, 18f, 20f, 18f)
                moveTo(18f, 15f)
                lineTo(21f, 18f)
                lineTo(18f, 21f)
                moveTo(3f, 18f)
                quadTo(7f, 18f, 9.5f, 14.5f)
                moveTo(14.5f, 9.5f)
                quadTo(17f, 6f, 20f, 6f)
                moveTo(18f, 3f)
                lineTo(21f, 6f)
                lineTo(18f, 9f)
            }
            Icon.REPEAT -> {
                moveTo(3f, 12f)
                quadTo(3f, 6f, 8f, 6f)
                lineTo(20f, 6f)
                moveTo(17f, 3f)
                lineTo(20f, 6f)
                lineTo(17f, 9f)
                moveTo(21f, 12f)
                quadTo(21f, 18f, 16f, 18f)
                lineTo(4f, 18f)
                moveTo(7f, 15f)
                lineTo(4f, 18f)
                lineTo(7f, 21f)
            }
            Icon.LIST -> for (y in 6..18 step 6) {
                moveTo(3f, y.toFloat())
                rLineTo(1f, 0f)
                moveTo(9f, y.toFloat())
                rLineTo(12f, 0f)
            }
            Icon.SEARCH -> {
                addCircle(10f, 10f, 7f, Path.Direction.CW)
                moveTo(15f, 15f)
                lineTo(21f, 21f)
            }
            Icon.BLUETOOTH -> {
                moveTo(5f, 6f)
                lineTo(18f, 16f)
                lineTo(11f, 22f)
                lineTo(11f, 2f)
                lineTo(18f, 8f)
                lineTo(5f, 18f)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val box = bounds
        canvas.save()
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.scale(box.width() / 24f, box.height() / 24f)
        canvas.drawPath(path, ink)
        canvas.restore()
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { ink.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { ink.colorFilter = filter }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
