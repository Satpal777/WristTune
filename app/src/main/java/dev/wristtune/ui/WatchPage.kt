package dev.wristtune.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.*
import android.widget.*
import dev.wristtune.ble.WatchService
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class Screen(val title: String, val icon: Icon) {
    PLAYER("Now Playing", Icon.PLAY), QUEUE("Up Next", Icon.LIST),
    SEARCH("Search", Icon.SEARCH), SETTINGS("Connection", Icon.BLUETOOTH)
}

val mint = Color.rgb(99, 241, 203)
val peach = Color.rgb(255, 185, 142)
val muted = Color.rgb(173, 190, 191)
val panel = Color.rgb(24, 35, 39)
val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

fun surface(color: Int, radius: Int) = GradientDrawable().apply {
    cornerRadius = radius.toFloat()
    setColor(color)
}

fun ripple(shape: GradientDrawable) =
    RippleDrawable(ColorStateList.valueOf(0x45FFFFFF), shape, null)

fun TextView.caption(value: String) {
    if (text != value) text = value
}

abstract class WatchPage(
    val host: MainActivity, val service: WatchService, private val screen: Screen
) : ScrollView(host) {
    protected val body = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val column = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(body, MATCH_PARENT, WRAP_CONTENT)
    }
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val slop = ViewConfiguration.get(host).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private val fieldBounds = Rect()
    protected var editor: EditText? = null
    private var canPage = false
    private var paging = false

    init {
        setWillNotDraw(false)
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(column, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (screen != Screen.PLAYER) {
            body.label(screen.title, 19, Color.WHITE, true).apply {
                setCompoundDrawablesWithIntrinsicBounds(Glyph(screen.icon, host.dp(21), mint), null, null, null)
                compoundDrawablePadding = host.dp(5)
                layoutParams.width = WRAP_CONTENT
                setPadding(0, 0, 0, host.dp(6))
            }
        }
    }

    protected fun addFace(face: View) = column.addView(face, 0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val size = minOf(width, height)
        // A square of side 0.68D fits inside the circle, with room for rounding.
        // Only the player face uses the whole diameter. Its details scroll below it.
        val inset = ceil(width * if (resources.configuration.isScreenRound) 0.16 else 0.06).toInt()
        if (screen == Screen.PLAYER) {
            val face = column.getChildAt(0)
            face.layoutParams.width = size
            face.layoutParams.height = size
            body.setPadding(inset, inset, inset, inset)
        } else {
            // Keep the list usable when the keyboard reduces the viewport.
            val vertical = ceil(size * 0.16).toInt()
            setPadding(0, vertical, 0, vertical)
            body.setPadding(inset, 0, inset, 0)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        val size = minOf(width, height).toFloat()
        val unit = size / 454f
        val center = width / 2f
        val player = screen == Screen.PLAYER
        // The player indicators travel with the face. List indicators stay outside the viewport.
        val y = if (player) 410f * unit else scrollY + 39f * unit
        if (player && y + 32f * unit < scrollY) return
        dots.strokeWidth = 7f * unit
        for (i in Screen.entries.indices) {
            val selected = i == screen.ordinal
            val x = center + (i - 1.5f) * 21f * unit
            dots.color = if (selected) mint else 0xff506165.toInt()
            val dx = if (selected) 4f * unit else 0f
            if (selected) canvas.drawLine(x - dx, y, x + dx, y, dots)
            else canvas.drawCircle(x, y, 3.5f * unit, dots)
        }
        if (column.bottom > scrollY + height - paddingBottom) {
            val top = if (player) 428f * unit else scrollY + height - 38f * unit
            dots.strokeWidth = 4f * unit
            dots.color = muted
            canvas.drawLine(center - 12f * unit, top, center, top + 6f * unit, dots)
            canvas.drawLine(center, top + 6f * unit, center + 12f * unit, top, dots)
        }
    }

    // Clipping hides scrolled rows under the indicators but doesn't disable their buttons.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        super.onInterceptTouchEvent(event) || (event.actionMasked == MotionEvent.ACTION_DOWN &&
            (event.y < paddingTop || event.y >= height - paddingBottom))

    // Cancel the pressed child once a horizontal swipe wins. Vertical drags and
    // typing keep the native ScrollView / EditText gesture handling.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x - startX
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                val field = editor
                canPage = !(field != null && field.isShown && field.getGlobalVisibleRect(fieldBounds)
                    && fieldBounds.contains(event.rawX.toInt(), event.rawY.toInt()))
                paging = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> canPage = false
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (canPage && !paging) {
                val dy = abs(event.y - startY)
                if (abs(dx) > slop && abs(dx) > dy * 2) {
                    paging = true
                    val cancel = MotionEvent.obtainNoHistory(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                } else if (dy > slop) {
                    canPage = false
                }
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP && paging && canPage && abs(dx) > width * 0.2f) {
            val index = screen.ordinal + if (dx < 0) 1 else -1
            Screen.entries.getOrNull(index)?.let(host::show)
        }
        return paging || super.dispatchTouchEvent(event)
    }

    abstract fun refresh()

    protected fun LinearLayout.label(value: String = "", size: Int = 14, tint: Int = muted,
                                     bold: Boolean = false): TextView = TextView(host).also {
        it.text = value
        it.textSize = size.toFloat()
        it.setTextColor(tint)
        if (bold) it.typeface = medium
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
            it.letterSpacing = 0f
            it.textSize = 14f
            it.minWidth = 0
            it.minHeight = host.dp(48)
            it.setTextColor(if (primary) Color.BLACK else mint)
            it.background = ripple(surface(if (primary) mint else panel, host.dp(26)))
            it.stateListAnimator = null
            it.setPadding(host.dp(3), host.dp(4), host.dp(3), host.dp(4))
            it.setOnClickListener { tap() }
            put(it, gap = 2)
        }

    protected fun View.enabled(value: Boolean) {
        if (isEnabled == value) return
        isEnabled = value
        alpha = if (value) 1f else 0.44f
    }

    protected fun LinearLayout.link(target: Screen) = action(target.title) { host.show(target) }.apply {
        setCompoundDrawablesWithIntrinsicBounds(Glyph(target.icon, host.dp(18), mint), null, null, null)
        setPadding(host.dp(12), host.dp(4), host.dp(12), host.dp(4))
        setTextColor(Color.WHITE)
    }
}
