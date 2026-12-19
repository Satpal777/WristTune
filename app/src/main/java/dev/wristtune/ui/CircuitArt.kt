package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View

/** A static display list, independent of the once-per-second progress ring. */
class CircuitArt(context: Context) : View(context) {
    private val asphalt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 120f, 160f, 0xff46403c.toInt(), 0xff171619.toInt(), Shader.TileMode.CLAMP)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val runoff = Path().apply {
        moveTo(0f, 15f)
        lineTo(112f, 0f)
        lineTo(176f, 0f)
        lineTo(176f, 19f)
        quadTo(64f, 43f, 0f, 72f)
        close()
    }
    private val curb = Path().apply {
        moveTo(180f, 21f)
        cubicTo(81f, 44f, 34f, 57f, 34f, 82f)
        cubicTo(34f, 104f, 90f, 140f, 126f, 166f)
        lineTo(180f, 166f)
        lineTo(180f, 137f)
        cubicTo(124f, 111f, 78f, 92f, 78f, 76f)
        cubicTo(78f, 58f, 120f, 45f, 180f, 29f)
        close()
    }
    private val stripes = Path().apply {
        addRect(151f, 20f, 163f, 40f, Path.Direction.CW)
        addRect(117f, 30f, 135f, 48f, Path.Direction.CW)
        addRect(79f, 39f, 99f, 58f, Path.Direction.CW)
        addRect(40f, 62f, 87f, 71f, Path.Direction.CW)
        moveTo(30f, 82f)
        lineTo(92f, 78f)
        lineTo(101f, 91f)
        lineTo(30f, 98f)
        close()
        moveTo(52f, 116f)
        lineTo(126f, 105f)
        lineTo(180f, 129f)
        lineTo(70f, 138f)
        close()
        op(curb, Path.Op.INTERSECT)
    }
    private val rubber = Path().apply {
        moveTo(14f, 160f)
        quadTo(-31f, 92f, 57f, 52f)
        moveTo(29f, 160f)
        quadTo(-23f, 92f, 58f, 54f)
        moveTo(176f, 46f)
        quadTo(44f, 81f, 176f, 116f)
        moveTo(176f, 51f)
        quadTo(65f, 82f, 176f, 111f)
    }

    init {
        background = surface(matte, context.dp(14))
        clipToOutline = true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width / 176f, height / 160f)
        canvas.drawRect(0f, 0f, 176f, 160f, asphalt)
        paint.style = Paint.Style.FILL
        paint.color = primaryRed
        canvas.drawPath(runoff, paint)
        paint.color = 0x33000000
        paint.strokeWidth = 2f
        canvas.drawLine(0f, 40f, 176f, 8f, paint)
        canvas.drawLine(0f, 47f, 176f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        canvas.drawPath(rubber, paint)
        paint.style = Paint.Style.FILL
        paint.color = 0xfffff4df.toInt()
        canvas.drawPath(curb, paint)
        paint.color = primaryRed
        canvas.drawPath(stripes, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = 0xfffff4df.toInt()
        canvas.drawPath(curb, paint)
        canvas.restore()
    }
}
