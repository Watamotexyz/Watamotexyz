package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.hardware.input.InputManager
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** The windows above the game: a click-through drawing layer, the button and its menu. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class Overlay(
    private val context: Context,
    private val screenWidth: Int,
    screenHeight: Int,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onScreenTap: (x: Float, y: Float) -> Unit,
    /** The menu was opened or closed. */
    private val onMenu: (isOpen: Boolean) -> Unit,
    /** Where the button is on the screen, now and every time it is moved. */
    private val onButtonMoved: (RectF) -> Unit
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
    private var menu: MenuView? = null
    private var menuClosedAt = 0L

    init {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) onScreenTap(event.rawX, event.rawY)
            true
        }
        windows.addView(view, viewParams)
        windows.addView(bubble, bubbleParams)
        onButtonMoved(buttonArea())
    }

    fun show(content: OverlayContent) {
        view.content = content
    }

    /** Calls [action] once everything that was changed so far has been drawn. */
    fun whenShown(action: () -> Unit) {
        val frames = Choreographer.getInstance()
        frames.postFrameCallback { frames.postFrameCallback { action() } }
    }

    /** Touchable only while asking the user to point at something; otherwise the game gets the touches. */
    fun setTouchable(touchable: Boolean) {
        viewParams.flags = if (touchable) BASE_FLAGS else CLICK_THROUGH
        windows.updateViewLayout(view, viewParams)
    }

    fun setBubbleVisible(visible: Boolean) {
        closeMenu()
        bubble.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun setBubbleState(state: BubbleView.State) {
        bubble.state = state
    }

    fun setPlaysAlone(alone: Boolean) {
        bubble.playsAlone = alone
    }

    fun showMenu(items: List<MenuView.Item>) {
        // Touching the button closes an open menu: do not open it again right away.
        if (menu != null || SystemClock.uptimeMillis() - menuClosedAt < 400) return closeMenu()
        val opened = MenuView(context, items, ::closeMenu)
        opened.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val gap = dp(8)
        val above = bubbleParams.y - gap - opened.measuredHeight
        windows.addView(opened, params(
            WindowManager.LayoutParams.WRAP_CONTENT, BASE_FLAGS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        ).apply {
            x = (bubbleParams.x + bubbleParams.width - opened.measuredWidth)
                .coerceIn(0, maxOf(0, screenWidth - opened.measuredWidth))
            y = if (above >= 0) above else bubbleParams.y + bubbleParams.height + gap
        })
        menu = opened
        onMenu(true)
    }

    private fun closeMenu() {
        menu?.let {
            windows.removeView(it)
            menuClosedAt = SystemClock.uptimeMillis()
            onMenu(false)
        }
        menu = null
    }

    /** Plays in place of the user, without touching our own button by mistake. */
    fun play(gesture: Gesture) {
        // The phone would drop one of the two fingers.
        if (bubble.isHeld) return
        closeMenu()
        when (gesture) {
            is Gesture.Touch -> gesture.places.firstOrNull(::isFree)?.let { Hand.touch(context, it, gesture.millis) }
            // Only the start matters: from there on, the game follows the finger everywhere.
            is Gesture.Slide ->
                if (isFree(gesture.from)) Hand.slide(context, gesture.from, gesture.to)
                else if (isFree(gesture.to)) Hand.slide(context, gesture.to, gesture.from)
            is Gesture.Path -> if (isFree(gesture.points[0])) Hand.follow(context, gesture.points, gesture.millis)
        }
    }

    private fun isFree(p: PointF): Boolean {
        val margin = dp(6).toFloat()
        return !buttonArea().apply { inset(-margin, -margin) }.contains(p.x, p.y)
    }

    private fun buttonArea() = with(bubbleParams) {
        RectF(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
    }

    fun remove() {
        closeMenu()
        windows.removeView(view)
        windows.removeView(bubble)
    }

    private fun moveBubble() {
        windows.updateViewLayout(bubble, bubbleParams)
        onButtonMoved(buttonArea())
    }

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
