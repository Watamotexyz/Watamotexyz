package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** The two windows above the game: a click-through drawing layer and the button. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class Overlay(
    private val context: Context,
    screenWidth: Int,
    screenHeight: Int,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onScreenTap: (x: Float, y: Float) -> Unit
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val view = OverlayView(context)
    private val viewParams = params(WindowManager.LayoutParams.MATCH_PARENT, CLICK_THROUGH).apply {
        // Android 12+ drops touches that pass through a more opaque overlay.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alpha = context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        }
    }
    private val bubbleParams = params(dp(52), BASE_FLAGS).apply {
        // Free on every game: right side, between the board and the chat.
        x = screenWidth - dp(60)
        y = (screenHeight * 0.862f).toInt()
    }
    private val bubble: BubbleView = BubbleView(context, onTap, onLongPress) { dx, dy ->
        bubbleParams.x += dx.toInt()
        bubbleParams.y += dy.toInt()
        moveBubble()
    }

    init {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) onScreenTap(event.rawX, event.rawY)
            true
        }
        windows.addView(view, viewParams)
        windows.addView(bubble, bubbleParams)
    }

    fun show(content: OverlayContent) {
        view.content = content
    }

    /** Touchable only while asking the user to point at something; otherwise the game gets the touches. */
    fun setTouchable(touchable: Boolean) {
        viewParams.flags = if (touchable) BASE_FLAGS else CLICK_THROUGH
        windows.updateViewLayout(view, viewParams)
    }

    fun setBubbleVisible(visible: Boolean) {
        bubble.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun setBubbleState(state: BubbleView.State) {
        bubble.state = state
    }

    fun remove() {
        windows.removeView(view)
        windows.removeView(bubble)
    }

    private fun moveBubble() = windows.updateViewLayout(bubble, bubbleParams)

    private fun params(size: Int, flags: Int) = WindowManager.LayoutParams(
        size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun dp(value: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics
    ).toInt()

    private companion object {
        const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        const val CLICK_THROUGH = BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }
}
