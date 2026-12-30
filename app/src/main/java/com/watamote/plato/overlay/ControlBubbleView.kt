package com.watamote.plato.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/**
 * Small draggable round button. A short press fires [onTap]; dragging moves it
 * via [onDrag]. Shows an "active" ring while calibrating.
 */
@SuppressLint("ViewConstructor")
class ControlBubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDrag: (dx: Float, dy: Float) -> Unit
) : View(context) {

    var active: Boolean = false
        set(v) { field = v; postInvalidate() }

    private val fill = Paint().apply {
        color = Color.argb(235, 76, 175, 80); isAntiAlias = true
    }
    private val ring = Paint().apply {
        color = Color.WHITE; style = Paint.Style.STROKE
        strokeWidth = 6f; isAntiAlias = true
    }
    private val activeRing = Paint().apply {
        color = Color.argb(255, 255, 235, 59); style = Paint.Style.STROKE
        strokeWidth = 8f; isAntiAlias = true
    }
    private val cross = Paint().apply {
        color = Color.WHITE; strokeWidth = 6f; isAntiAlias = true
    }

    private var downX = 0f; private var downY = 0f
    private var moved = false

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(cx, cy) - 8f
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, if (active) activeRing else ring)
        // crosshair icon
        canvas.drawLine(cx - r * 0.4f, cy, cx + r * 0.4f, cy, cross)
        canvas.drawLine(cx, cy - r * 0.4f, cx, cy + r * 0.4f, cross)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX; downY = event.rawY; moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX; val dy = event.rawY - downY
                if (kotlin.math.hypot(dx, dy) > 16f) {
                    moved = true
                    onDrag(dx, dy)
                    downX = event.rawX; downY = event.rawY
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) onTap()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
