package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** A single watch face, scaled uniformly from the Watch4's 454 px diameter.
 * The controls remain individual platform buttons for focus, TalkBack and ripples. */
class PlayerFace(context: Context) : FrameLayout(context) {
    private val ring = ProgressRing(context).also { addView(it) }
    val state = line(mint, medium).apply { letterSpacing = 0.09f }
    val title = line(Color.WHITE, Typeface.DEFAULT_BOLD)
    val artist = line(peach, medium)
    val album = line(muted)
    val previous = control(Icon.PREVIOUS, "Previous")
    val play = control(Icon.PLAY, "Play", Color.BLACK)
    val next = control(Icon.NEXT, "Next")
    val down = control(Icon.MINUS, "Volume down", mint)
    val time = line(Color.WHITE, medium).apply { fontFeatureSettings = "tnum" }
    val volume = line(mint, medium)
    val up = control(Icon.PLUS, "Volume up", mint)
    private val playIcon = play.drawable
    private val pauseIcon = Glyph(Icon.PAUSE, 24, Color.BLACK)
    private var diameter = 0

    private fun line(color: Int, face: Typeface = Typeface.DEFAULT) = TextView(context).also {
        it.typeface = face
        it.setTextColor(color)
        it.gravity = Gravity.CENTER
        it.includeFontPadding = false
        it.maxLines = 1
        it.ellipsize = TextUtils.TruncateAt.END
        addView(it)
    }

    private fun control(icon: Icon, name: String, tint: Int = Color.WHITE) = ImageButton(context).also {
        it.contentDescription = name
        it.setImageDrawable(Glyph(icon, 24, tint))
        it.scaleType = ImageView.ScaleType.FIT_CENTER
        it.stateListAnimator = null
        addView(it)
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        if (size != diameter) {
            diameter = size
            // The top chords are short. Bound each line by its upper corners,
            // and keep full, wrapping metadata in the scrollable details below.
            state.place(52, 146, 28, 21)
            title.place(94, 254, 50, 39)
            artist.place(139, 332, 38, 29)
            album.place(174, 352, 32, 24)
            previous.place(97, 251, 110, 90, 48)
            play.place(227, 251, 116, 112, 60, mint)
            next.place(357, 251, 110, 90, 48)
            down.place(127, 365, 108, 64, 39)
            up.place(327, 365, 108, 64, 39)
            time.place(336, 144, 32, 22)
            volume.place(376, 102, 36, 27)
            volume.setCompoundDrawablesWithIntrinsicBounds(Glyph(Icon.VOLUME, px(30), mint), null, null, null)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun px(value: Int) = (value * diameter / 454f).roundToInt()

    private fun View.box(x: Int, y: Int, w: Int, h: Int) {
        val params = layoutParams as LayoutParams
        params.width = px(w)
        params.height = px(h)
        params.leftMargin = px(x - w / 2)
        params.topMargin = px(y - h / 2)
        params.gravity = Gravity.TOP or Gravity.LEFT
    }

    private fun TextView.place(y: Int, w: Int, h: Int, font: Int) {
        box(227, y, w, h)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(font).toFloat())
    }

    private fun ImageButton.place(x: Int, y: Int, hit: Int, disc: Int, glyph: Int, fill: Int = panel) {
        box(x, y, hit, hit)
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
        }
        background = InsetDrawable(ripple(circle), px((hit - disc) / 2))
        val pad = px((hit - glyph) / 2)
        setPadding(pad, pad, pad, pad)
    }
}

/** Leave a gap at six o'clock for the page and scroll indicators. */
private class ProgressRing(context: Context) : View(context) {
    var fraction = 0f
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val scale = width / 454f
        canvas.save()
        canvas.scale(scale, scale)
        // Solid translucent strokes give the play button and playhead a soft edge.
        ink.style = Paint.Style.FILL
        ink.color = 0x2363f1cb
        canvas.drawCircle(227f, 251f, 62f, ink)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 7f
        ink.color = panel
        canvas.drawArc(12f, 12f, 442f, 442f, 112f, 316f, false, ink)
        if (fraction > 0f) {
            val sweep = 316f * fraction
            ink.color = mint
            canvas.drawArc(12f, 12f, 442f, 442f, 112f, sweep, false, ink)
            val angle = Math.toRadians(112.0 + sweep)
            val x = 227f + 215f * cos(angle).toFloat()
            val y = 227f + 215f * sin(angle).toFloat()
            ink.style = Paint.Style.FILL
            ink.color = 0x44ffb98e
            canvas.drawCircle(x, y, 11f, ink)
            ink.color = peach
            canvas.drawCircle(x, y, 7f, ink)
        }
        canvas.restore()
    }
}
