package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** The windows above the game: a click-through drawing layer, the button and its panel. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class Overlay(
    private val context: Context,
    screenWidth: Int,
    screenHeight: Int,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onScreenTap: (x: Float, y: Float) -> Unit,
    /** The panel was opened or closed. */
    private val onPanel: (isOpen: Boolean) -> Unit,
    /** What the user chose there. */
    private val onAction: (PanelView.Action) -> Unit,
    /** Where the button is on the screen, now and every time it is moved. */
    private val onButtonMoved: (RectF) -> Unit,
    /** The user touched one of the [setPads]. */
    onPadTap: (x: Float, y: Float) -> Unit
) {
    /** Free on every game: right side, between the board and the chat. */
    private val homeX = screenWidth - dp(60)
    private val homeY = (screenHeight * 0.862f).toInt()
    private val windows = context.getSystemService(WindowManager::class.java)
    private val view = OverlayView(context)
    private val viewParams = params(WindowManager.LayoutParams.MATCH_PARENT, CLICK_THROUGH).apply {
        // Android 12+ drops touches that pass through a more opaque overlay.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alpha = context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        }
    }
    private val bubbleParams = params(dp(52), BASE_FLAGS).apply {
        x = homeX
        y = homeY
    }
    private val bubble: BubbleView = BubbleView(context, onTap, onLongPress) { dx, dy ->
        bubbleParams.x += dx.toInt()
        bubbleParams.y += dy.toInt()
        moveBubble()
    }
    /** Under the button, which must stay within reach. */
    private val pads = List(2) { TouchPad(context, onPadTap).apply { visibility = View.GONE } }
    private val padParams = pads.map { params(1, BASE_FLAGS) }
    /** Where they are now: none when the game gets the touches. */
    private var padAreas: List<RectF> = emptyList()
    private var panel: PanelView? = null
    private val main = Handler(Looper.getMainLooper())

    init {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) onScreenTap(event.rawX, event.rawY)
            true
        }
        windows.addView(view, viewParams)
        for ((pad, params) in pads.zip(padParams)) windows.addView(pad, params)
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
        closePanel()
        bubble.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun setBubbleState(state: BubbleView.State) {
        bubble.state = state
    }

    fun showPanel(state: PanelView.State) {
        if (panel != null) return
        val opened = PanelView(context, state, onAction, ::closePanel)
        windows.addView(opened, params(WindowManager.LayoutParams.MATCH_PARENT, BASE_FLAGS))
        panel = opened
        onPanel(true)
    }

    private fun closePanel() {
        val closed = panel ?: return
        panel = null
        windows.removeView(closed)
        onPanel(false)
    }

    /** These parts of the screen are for us from now on, and not for the game. */
    fun setPads(areas: List<RectF>) {
        if (areas == padAreas) return
        padAreas = areas
        for ((i, pad) in pads.withIndex()) {
            val area = areas.getOrNull(i)
            if (area != null) windows.updateViewLayout(pad, padParams[i].apply {
                x = area.left.toInt()
                y = area.top.toInt()
                width = area.width().toInt()
                height = area.height().toInt()
            })
            pad.visibility = if (area != null && !bubble.isFixed) View.VISIBLE else View.GONE
        }
    }

    /**
     * Touches the game in place of the user, and never our own windows.
     * @param isBare hides everything of ours meanwhile
     * @param then on another thread, once that is over
     */
    fun touch(order: Hand.Order, isBare: Boolean, then: (Hand.Answer) -> Unit) {
        // The phone would drop one of the two fingers.
        if (panel != null || bubble.isHeld) return then(Hand.Answer.CANCELLED)
        bubble.isFixed = true
        val button = buttonArea().apply { inset(-dp(6).toFloat(), -dp(6).toFloat()) }
        val hides = isBare || order.points.any { button.contains(it.x, it.y) }
        val send = {
            Hand.send(context, order) { answer ->
                main.post {
                    bubble.isFixed = false
                    if (hides) setVisible(true)
                    for (i in padAreas.indices) pads[i].visibility = View.VISIBLE
                }
                then(answer)
            }
        }
        if (!hides && padAreas.isEmpty()) return send()
        for (pad in pads) pad.visibility = View.GONE
        if (hides) setVisible(false)
        whenShown(send)
    }

    /** Puts the button back to where it does not hide anything. */
    fun bringButtonHome() {
        bubbleParams.x = homeX
        bubbleParams.y = homeY
        moveBubble()
    }

    private fun setVisible(isVisible: Boolean) {
        val now = if (isVisible) View.VISIBLE else View.INVISIBLE
        view.visibility = now
        bubble.visibility = now
    }

    private fun buttonArea() = with(bubbleParams) {
        RectF(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
    }

    fun remove() {
        closePanel()
        windows.removeView(view)
        for (pad in pads) windows.removeView(pad)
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
