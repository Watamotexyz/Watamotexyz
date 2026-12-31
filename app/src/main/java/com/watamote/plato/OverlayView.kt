package com.watamote.plato

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import kotlin.math.hypot

/** What the full-screen layer draws, in screen pixels. */
data class OverlayContent(
    val status: String? = null,
    val statusY: Float = 0f,
    val prompt: String? = null,
    val ball: PointF? = null,
    val ballRadius: Float = 0f,
    val holes: List<PointF> = emptyList(),
    val shot: List<PointF> = emptyList(),
    val sinks: Boolean = false,
    val route: List<PointF> = emptyList(),
    val uncertainFrom: Int = -1,
    val debug: Bitmap? = null,
    val debugScale: Float = 1f
)

class OverlayView(context: Context) : View(context) {

    var content = OverlayContent()
        set(value) {
            field = value
            invalidate()
        }

    private val location = IntArray(2)

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val shadow = stroke(Color.argb(190, 0, 0, 0), 15f)
    private val aim = stroke(Color.YELLOW, 8f)
    private val uncertain = stroke(Color.rgb(255, 140, 0), 8f)
    private val later = stroke(Color.WHITE, 5f).apply { pathEffect = DashPathEffect(floatArrayOf(18f, 16f), 0f) }
    private val ballRing = stroke(Color.rgb(50, 255, 80), 5f)
    private val holeRing = stroke(Color.rgb(0, 229, 255), 6f)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 140, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
        setShadowLayer(6f, 2f, 2f, Color.BLACK)
    }

    override fun onDraw(canvas: Canvas) {
        // The window may start below the status bar: everything is given in screen coordinates.
        getLocationOnScreen(location)
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        val c = content
        val centerX = location[0] + width / 2f

        c.prompt?.let {
            canvas.drawColor(Color.argb(110, 0, 0, 0))
            canvas.drawText(it, centerX, location[1] + height * 0.2f, text)
            return
        }
        c.debug?.let {
            canvas.drawBitmap(it, null, RectF(0f, 0f, it.width * c.debugScale, it.height * c.debugScale), null)
        }
        if (c.route.size > 1) canvas.drawPath(pathOf(c.route), later)
        drawShot(canvas, c)
        c.ball?.let { canvas.drawCircle(it.x, it.y, c.ballRadius + 10f, ballRing) }
        c.holes.forEach { canvas.drawCircle(it.x, it.y, 24f, holeRing) }
        c.status?.let { canvas.drawText(it, centerX, c.statusY, text) }
    }

    private fun drawShot(canvas: Canvas, c: OverlayContent) {
        if (c.shot.size < 2) return
        val points = c.shot.toMutableList()
        // Start the line outside the ball so that the ball stays visible to the next look.
        val (a, b) = points
        val length = hypot(b.x - a.x, b.y - a.y)
        val trim = (c.ballRadius + 14f).coerceAtMost(length)
        if (length > 0f) points[0] = PointF(a.x + (b.x - a.x) * trim / length, a.y + (b.y - a.y) * trim / length)

        canvas.drawPath(pathOf(points), shadow)
        for (i in 0 until points.size - 1) {
            val paint = if (c.uncertainFrom in 0..i) uncertain else aim
            canvas.drawLine(points[i].x, points[i].y, points[i + 1].x, points[i + 1].y, paint)
        }
        for (i in 1 until points.size - 1) canvas.drawCircle(points[i].x, points[i].y, 9f, dot)
        if (!c.sinks) canvas.drawCircle(points.last().x, points.last().y, 18f, aim)
    }

    private fun pathOf(points: List<PointF>) = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (p in points.drop(1)) lineTo(p.x, p.y)
    }
}
