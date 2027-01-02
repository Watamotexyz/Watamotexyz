package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/** The portal: a small draggable button that opens the panel. Its color tells whose turn it is. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class BubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onDrag: (dx: Float, dy: Float) -> Unit
) : View(context) {

    enum class State(colors: ColorMatrix?) {
        /** Gray. */
        IDLE(ColorMatrix().apply { setSaturation(0.12f) }),
        /** Orange, and it turns. */
        THINKING(
            ColorMatrix(
                floatArrayOf(
                    0f, 1.1f, 0f, 0f, 20f,
                    0.1f, 0.6f, 0f, 0f, 0f,
                    0f, 0f, 0.4f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        ),
        /** Green, as it is drawn. */
        MY_TURN(null);

        val filter = colors?.let(::ColorMatrixColorFilter)
    }

    var state = State.IDLE
        set(value) {
            field = value
            portal.colorFilter = value.filter
            invalidate()
        }

    private val portal = requireNotNull(context.getDrawable(R.drawable.portal)).mutate().apply { colorFilter = State.IDLE.filter }

    /** A finger is on it. */
    var isHeld = false
        private set
    /** While the game is touched in place of the user: that must not take the button along. */
    var isFixed = false

    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var longPressed = false
    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        // The picture has some room around the portal.
        val more = (width * 0.05f).toInt()
        portal.setBounds(-more, -more, width + more, height + more)
    }

    override fun onDraw(canvas: Canvas) {
        // Only while thinking: each change on the screen is a new image to look at.
        val isTurning = state == State.THINKING
        if (isTurning) canvas.rotate(SystemClock.uptimeMillis() % TURN_MS * 360f / TURN_MS, width / 2f, height / 2f)
        portal.draw(canvas)
        if (isTurning) postInvalidateDelayed(FRAME_MS)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isHeld = true
                lastX = event.rawX
                lastY = event.rawY
                moved = false
                longPressed = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastX
                val dy = event.rawY - lastY
                if (isFixed) {
                    lastX = event.rawX
                    lastY = event.rawY
                } else if (moved || hypot(dx, dy) > ViewConfiguration.get(context).scaledTouchSlop) {
                    removeCallbacks(longPress)
                    moved = true
                    onDrag(dx, dy)
                    lastX = event.rawX
                    lastY = event.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                isHeld = false
                removeCallbacks(longPress)
                if (!moved && !longPressed) onTap()
            }
            MotionEvent.ACTION_CANCEL -> {
                isHeld = false
                removeCallbacks(longPress)
            }
        }
        return true
    }

    private companion object {
        const val TURN_MS = 1600L
        const val FRAME_MS = 60L
    }
}
