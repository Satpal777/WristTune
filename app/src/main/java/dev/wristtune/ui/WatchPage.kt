package dev.wristtune.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.*
import android.widget.*
import dev.wristtune.ble.WatchService
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class Screen { PLAYER, QUEUE, SEARCH, SETTINGS }

val mint = Color.rgb(99, 241, 203)
val peach = Color.rgb(255, 185, 142)
val muted = Color.rgb(171, 188, 194)
val panel = Color.rgb(29, 40, 45)
fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

/** Keep the resting first and last rows inside the round display's safe square.
 * Everything between them can be brought to the center, even with large fonts. */
abstract class WatchPage(val host: MainActivity, val service: WatchService) : ScrollView(host) {
    protected val body = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    init {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(host.dp(14))
        addView(body, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    // Size the child before its first measure, including after permission dialogs.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inset = ceil(width * if (resources.configuration.isScreenRound) 0.16 else 0.07).toInt()
        body.setPadding(inset, inset, inset, inset)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    abstract fun refresh()

    protected fun LinearLayout.label(value: String = "", size: Int = 14, tint: Int = muted,
                                     bold: Boolean = false): TextView = TextView(host).also {
        it.text = value
        it.textSize = size.toFloat()
        it.setTextColor(tint)
        if (bold) it.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        it.gravity = Gravity.CENTER
        it.setPadding(0, host.dp(2), 0, host.dp(2))
        put(it)
    }

    protected fun LinearLayout.group(horizontal: Boolean = false) = LinearLayout(host).also {
        it.gravity = Gravity.CENTER
        it.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        put(it)
    }

    protected fun LinearLayout.put(view: View, height: Int = WRAP_CONTENT, gap: Int = 0) {
        val row = orientation == LinearLayout.HORIZONTAL
        val params = if (row) LinearLayout.LayoutParams(0, height, 1f)
            else LinearLayout.LayoutParams(MATCH_PARENT, height)
        val margin = host.dp(gap)
        params.setMargins(margin, margin, margin, margin)
        addView(view, params)
    }

    protected fun LinearLayout.action(value: String, primary: Boolean = false, tap: () -> Unit): Button =
        Button(host).also {
            it.text = value
            it.isAllCaps = false
            it.textSize = 14f
            it.minWidth = 0
            it.minHeight = host.dp(44)
            it.setTextColor(if (primary) Color.BLACK else mint)
            it.background = pill(primary)
            it.setPadding(host.dp(3), host.dp(4), host.dp(3), host.dp(4))
            it.setOnClickListener { tap() }
            put(it, gap = 2)
        }

    protected fun pill(primary: Boolean): RippleDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = host.dp(26).toFloat()
            setColor(if (primary) mint else panel)
        }
        return RippleDrawable(android.content.res.ColorStateList.valueOf(0x50FFFFFF), shape, null)
    }

    protected fun View.enabled(value: Boolean) {
        isEnabled = value
        alpha = if (value) 1f else 0.42f
    }

    protected fun back() = body.action("‹  Now Playing") { host.show(Screen.PLAYER) }
}
