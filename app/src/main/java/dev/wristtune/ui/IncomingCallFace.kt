package dev.wristtune.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.ImageView
import dev.wristtune.protocol.Ancs.Action
import dev.wristtune.protocol.IncomingCall
import dev.wristtune.protocol.callerInitials
import kotlin.math.ceil

internal class IncomingCallFace(
    context: Context, val call: IncomingCall, private val respond: (Action?) -> Unit
) : WatchFace(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 7f }
    val clock = line(Color.WHITE, headline)
    private val title = line(Color.WHITE, headline).apply {
        text = "INCOMING CALL"
        letterSpacing = 0.28f
        isAccessibilityHeading = true
    }
    private val bar = RacingBar(context).also { addView(it) }
    private val initials = line(Color.WHITE, headline).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val phone = ImageView(context).also {
        it.setImageDrawable(Glyph(Icon.PHONE, 24, Color.WHITE))
        addView(it)
    }
    private val name = line(Color.WHITE, headline).apply {
        paint.isFakeBoldText = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private inner class Choice(icon: Icon, label: String, val color: Int, action: Action?) {
        val button = control(icon, label).apply { setOnClickListener { respond(action) } }
        val caption = line(Color.WHITE, headline).apply {
            text = label
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun layout(x: Int) {
            val hit = maxOf(108, ceil(context.dp(48) * 454f / diameter).toInt())
            button.place(x, 337, hit, 92, 56, color)
            caption.place(399, 110, 30, 21, x)
        }
    }

    private val decline = if (call.allows(Action.DECLINE))
        Choice(Icon.HANG_UP, "Decline", primaryRed, Action.DECLINE) else null
    private val answer = if (call.allows(Action.ANSWER))
        Choice(Icon.PHONE, "Answer", Color.rgb(36, 196, 78), Action.ANSWER) else null
    private val dismiss = if (decline == null && answer == null)
        Choice(Icon.DISMISS, "Dismiss", panel, null) else null

    init {
        setBackgroundColor(Color.BLACK)
        setWillNotDraw(false)
    }

    fun matches(current: IncomingCall) = current === call &&
        (answer != null) == current.allows(Action.ANSWER) &&
        (decline != null) == current.allows(Action.DECLINE)

    fun refresh() {
        val caller = call.caller
        val display = caller.ifEmpty { "Unknown caller" }
        if (name.text == display) return
        name.text = display
        val letters = callerInitials(caller)
        initials.text = letters
        phone.visibility = if (letters.isEmpty()) VISIBLE else GONE
    }

    override fun arrange() {
        clock.place(64, 160, 36, 26)
        title.place(101, 292, 30, 19)
        bar.box(227, 123, 94, 7)
        initials.place(180, 82, 58, 35)
        phone.box(227, 180, 46, 46)
        name.place(251, 400, 62, 46)
        decline?.layout(if (answer == null) 227 else 160)
        answer?.layout(if (decline == null) 227 else 294)
        dismiss?.layout(227)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        val scale = width / 454f
        canvas.scale(scale, scale)
        ink.color = panel
        canvas.drawCircle(227f, 180f, 42f, ink)
        canvas.translate(227f, 227f)
        canvas.rotate(162f)
        for (i in 0..36) {
            ink.color = if (i < 24) primaryRed else 0xff43454a.toInt()
            canvas.drawLine(198f, 0f, 214f, 0f, ink)
            canvas.rotate(6f)
        }
        canvas.restore()
    }
}
