package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Small draggable button: tap for the menu, long press to show what was detected. Its color tells
 * whose turn it is.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class BubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onDrag: (dx: Float, dy: Float) -> Unit
) : View(context) {

    enum class State(val color: Int) {
        IDLE(Color.argb(225, 96, 110, 122)),
        THINKING(Color.argb(225, 255, 152, 0)),
        MY_TURN(Color.argb(225, 76, 175, 80))
    }

    var state = State.IDLE
        set(value) {
            field = value
            fill.color = value.color
            invalidate()
        }

    /** The games are played without the user, when that is possible. */
    var playsAlone = false
        set(value) {
            field = value
            invalidate()
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = State.IDLE.color }
    private val auto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var longPressed = false
    /** There is a finger on it. */
    var isHeld = false
        private set
    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 4f
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, line)
        if (playsAlone) {
            auto.textSize = r * 0.62f
            canvas.drawText("AUTO", cx, cy + r * 0.22f, auto)
            return
        }
        canvas.drawLine(cx - r * 0.45f, cy, cx + r * 0.45f, cy, line)
        canvas.drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.45f, line)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        isHeld = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.rawX
                lastY = event.rawY
                moved = false
                longPressed = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastX
                val dy = event.rawY - lastY
                if (moved || hypot(dx, dy) > ViewConfiguration.get(context).scaledTouchSlop) {
                    removeCallbacks(longPress)
                    moved = true
                    onDrag(dx, dy)
                    lastX = event.rawX
                    lastY = event.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!moved && !longPressed) onTap()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }
}
