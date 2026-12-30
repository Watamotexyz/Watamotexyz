package com.watamote.plato.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import com.watamote.plato.analysis.CalibrationStore
import com.watamote.plato.analysis.FrameStore
import com.watamote.plato.analysis.GameState
import com.watamote.plato.analysis.GameStateBus

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private var drawView: OverlayView? = null
    private var bubble: ControlBubbleView? = null
    private lateinit var drawParams: WindowManager.LayoutParams
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var unsubscribe: (() -> Unit)? = null

    private val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        addDrawLayer()
        addBubble()
        unsubscribe = GameStateBus.subscribe { s -> drawView?.updateState(s) }
    }

    private fun addDrawLayer() {
        drawParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            idleDrawFlags(),
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val v = OverlayView(this)
        v.setOnTouchListener { _, event -> onCalibrationTouch(event) }
        drawView = v
        wm.addView(v, drawParams)
    }

    private fun idleDrawFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun calibratingDrawFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun addBubble() {
        val size = dp(64)
        bubbleParams = WindowManager.LayoutParams(
            size, size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(160)
        }
        val b = ControlBubbleView(this, onTap = { onBubbleTap() }, onDrag = { dx, dy ->
            bubbleParams.x += dx.toInt()
            bubbleParams.y += dy.toInt()
            runCatching { wm.updateViewLayout(bubble, bubbleParams) }
        })
        bubble = b
        wm.addView(b, bubbleParams)
    }

    private fun onBubbleTap() {
        if (CalibrationStore.isCalibrating) {
            // cancel
            CalibrationStore.mode = CalibrationStore.Mode.IDLE
            setDrawTouchable(false)
        } else {
            CalibrationStore.ball = null
            CalibrationStore.hole = null
            CalibrationStore.hasBallColor = false
            CalibrationStore.mode = CalibrationStore.Mode.AWAIT_BALL
            setDrawTouchable(true)
        }
        bubble?.active = CalibrationStore.isCalibrating
        refreshPrompt()
    }

    private fun onCalibrationTouch(event: MotionEvent): Boolean {
        if (!CalibrationStore.isCalibrating) return false
        if (event.action != MotionEvent.ACTION_DOWN) return true
        val p = PointF(event.rawX, event.rawY)
        when (CalibrationStore.mode) {
            CalibrationStore.Mode.AWAIT_BALL -> {
                CalibrationStore.ball = p
                FrameStore.sampleColor(p.x, p.y)?.let {
                    CalibrationStore.ballColor = it
                    CalibrationStore.hasBallColor = true
                }
                CalibrationStore.mode = CalibrationStore.Mode.AWAIT_HOLE
            }
            CalibrationStore.Mode.AWAIT_HOLE -> {
                CalibrationStore.hole = p
                CalibrationStore.mode = CalibrationStore.Mode.IDLE
                setDrawTouchable(false)
                bubble?.active = false
            }
            CalibrationStore.Mode.IDLE -> {}
        }
        refreshPrompt()
        return true
    }

    private fun setDrawTouchable(touchable: Boolean) {
        drawParams.flags = if (touchable) calibratingDrawFlags() else idleDrawFlags()
        runCatching { wm.updateViewLayout(drawView, drawParams) }
    }

    private fun refreshPrompt() {
        drawView?.updateState(
            GameState(
                detected = CalibrationStore.ball != null,
                ball = CalibrationStore.ball,
                hole = CalibrationStore.hole,
                calibrating = CalibrationStore.isCalibrating,
                prompt = CalibrationStore.promptText
            )
        )
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        unsubscribe?.invoke()
        drawView?.let { runCatching { wm.removeView(it) } }
        bubble?.let { runCatching { wm.removeView(it) } }
        drawView = null; bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) { ctx.startService(Intent(ctx, OverlayService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, OverlayService::class.java)) }
    }
}
