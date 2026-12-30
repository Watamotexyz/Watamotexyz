package com.watamote.plato.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.view.View
import com.watamote.plato.analysis.GameState

class OverlayView(context: Context) : View(context) {

    private var state: GameState = GameState.EMPTY

    private val linePaint = Paint().apply {
        color = Color.YELLOW; strokeWidth = 8f
        style = Paint.Style.STROKE; isAntiAlias = true
    }
    private val shadowPaint = Paint().apply {
        color = Color.argb(180, 0, 0, 0); strokeWidth = 14f
        style = Paint.Style.STROKE; isAntiAlias = true
    }
    private val ballPaint = Paint().apply {
        color = Color.argb(230, 50, 255, 80); strokeWidth = 6f
        style = Paint.Style.STROKE; isAntiAlias = true
    }
    private val holePaint = Paint().apply {
        color = Color.argb(230, 0, 229, 255); strokeWidth = 6f
        style = Paint.Style.STROKE; isAntiAlias = true
    }
    private val dimPaint = Paint().apply { color = Color.argb(120, 0, 0, 0) }
    private val promptPaint = Paint().apply {
        color = Color.WHITE; textSize = 60f; isAntiAlias = true
        textAlign = Paint.Align.CENTER
        setShadowLayer(6f, 2f, 2f, Color.BLACK)
    }
    private val infoPaint = Paint().apply {
        color = Color.WHITE; textSize = 34f; isAntiAlias = true
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }

    fun updateState(s: GameState) {
        state = s
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = state

        if (s.calibrating) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
            canvas.drawText(s.prompt, width / 2f, height * 0.28f, promptPaint)
            // show what's already set
            s.ball?.let { canvas.drawCircle(it.x, it.y, 26f, ballPaint) }
            s.hole?.let { canvas.drawCircle(it.x, it.y, 26f, holePaint) }
            return
        }

        if (s.ball == null && s.hole == null) {
            canvas.drawText("Plato Helper — touche le bouton pour calibrer", 40f, 90f, infoPaint)
            return
        }

        drawPath(canvas, s.trajectory)
        s.ball?.let {
            canvas.drawCircle(it.x, it.y, 24f, ballPaint)
        }
        s.hole?.let {
            canvas.drawCircle(it.x, it.y, 24f, holePaint)
            canvas.drawCircle(it.x, it.y, 6f, holePaint)
        }
        if (s.label.isNotEmpty()) canvas.drawText(s.label, 40f, 90f, infoPaint)
    }

    private fun drawPath(canvas: Canvas, points: List<PointF>) {
        if (points.size < 2) return
        for (pass in 0..1) {
            val paint = if (pass == 0) shadowPaint else linePaint
            for (i in 0 until points.size - 1) {
                val a = points[i]; val b = points[i + 1]
                canvas.drawLine(a.x, a.y, b.x, b.y, paint)
            }
        }
    }
}
