package dev.wristtune.ui

import android.content.Context
import android.graphics.Color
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
import kotlin.math.roundToInt

/** Scale a 454-unit layout while retaining platform button focus, ripples and accessibility. */
abstract class WatchFace(context: Context) : FrameLayout(context) {
    protected var diameter = 0
        private set

    protected abstract fun arrange()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        if (size != diameter) {
            diameter = size
            arrange()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    protected fun line(color: Int, face: Typeface = italic) = TextView(context).also {
        it.typeface = face
        it.textScaleX = 0.92f
        it.setPadding(4, 0, 4, 0)
        it.setTextColor(color)
        it.gravity = Gravity.CENTER
        it.includeFontPadding = false
        it.maxLines = 1
        it.ellipsize = TextUtils.TruncateAt.END
        addView(it)
    }

    protected fun control(icon: Icon, name: String) = ImageButton(context).also {
        it.contentDescription = name
        it.setImageDrawable(Glyph(icon, 24, Color.WHITE))
        it.scaleType = ImageView.ScaleType.FIT_CENTER
        it.stateListAnimator = null
        addView(it)
    }

    private fun px(value: Int) = (value * diameter / 454f).roundToInt()

    protected fun View.box(x: Int, y: Int, w: Int, h: Int) {
        val params = layoutParams as LayoutParams
        params.width = px(w)
        params.height = px(h)
        params.leftMargin = px(x - w / 2)
        params.topMargin = px(y - h / 2)
        params.gravity = Gravity.TOP or Gravity.LEFT
    }

    protected fun TextView.place(y: Int, w: Int, h: Int, font: Int, x: Int = 227) {
        box(x, y, w, h)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(font).toFloat())
    }

    protected fun ImageButton.place(x: Int, y: Int, hit: Int, disc: Int, glyph: Int, fill: Int = panel) {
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

