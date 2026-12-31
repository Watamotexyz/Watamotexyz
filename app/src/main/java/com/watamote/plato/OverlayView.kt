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
import com.watamote.plato.core.AimReader
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What the full-screen layer draws. All coordinates are screen pixels. */
class OverlayContent(
    val title: String? = null,
    val subtitle: String? = null,
    /** Middle of the text panel. */
    val textY: Float = 0f,
    /** Turns the title green. */
    val good: Boolean = false,
    /** Dims the screen while the user is asked to point at something. */
    val prompt: String? = null,
    val golf: GolfDrawing? = null,
    val four: FourDrawing? = null,
    val debug: Bitmap? = null,
    val debugScale: Float = 1f
)

class GolfDrawing(
    val ball: PointF,
    val ballRadius: Float,
    /** Where the tip of the game's white arrow must be: right direction and right strength. */
    val target: PointF,
    val aligned: Boolean,
    val shot: List<PointF>,
    /** The ball stops at the end of [shot] instead of reaching a hole or a portal. */
    val stops: Boolean,
    /** Shot expected after this one. */
    val next: List<PointF>
)

class FourDrawing(
    val landing: PointF,
    val cellRadius: Float,
    val gridTop: Float,
    /** Middle of the columns that let the opponent win. */
    val avoid: List<Float>,
    /** Pieces as they were recognized, to check them. */
    val mine: List<PointF> = emptyList(),
    val theirs: List<PointF> = emptyList()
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

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun sp(size: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    private fun text(size: Float) = fill(Color.WHITE).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(size)
    }

    private val dark = Color.rgb(30, 30, 30)
    private val green = Color.rgb(50, 255, 80)
    private val pathShadow = stroke(dark, 11f)
    private val path = stroke(AimReader.GUIDE_COLOR, 7f)
    private val guide = stroke(AimReader.GUIDE_COLOR, 3.5f)
    private val dashes = DashPathEffect(floatArrayOf(18f, 18f), 0f)
    private val nextShadow = stroke(dark, 7f).apply { pathEffect = dashes; strokeCap = Paint.Cap.BUTT }
    private val next = stroke(AimReader.GUIDE_COLOR, 4f).apply { pathEffect = dashes; strokeCap = Paint.Cap.BUTT }
    private val rebound = fill(Color.rgb(255, 140, 0))
    private val ballRing = stroke(green, 5f)
    private val targetShadow = stroke(dark, 11f)
    private val target = stroke(Color.rgb(255, 0, 160), 6f)
    private val targetGood = stroke(Color.rgb(0, 210, 70), 6f)
    private val cross = stroke(Color.rgb(255, 70, 70), 9f)
    private val pick = fill(green)
    private val panel = fill(Color.argb(195, 0, 0, 0))
    private val title = text(20f).apply { isFakeBoldText = true }
    private val subtitle = text(13f).apply { color = Color.rgb(225, 225, 225) }

    override fun onDraw(canvas: Canvas) {
        // The window may start below the status bar: everything is given in screen coordinates.
        getLocationOnScreen(location)
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        val c = content
        val centerX = location[0] + width / 2f

        c.prompt?.let {
            canvas.drawColor(Color.argb(110, 0, 0, 0))
            drawText(canvas, centerX, location[1] + height * 0.2f, it, null, false)
            return
        }
        c.debug?.let {
            canvas.drawBitmap(it, null, RectF(0f, 0f, it.width * c.debugScale, it.height * c.debugScale), null)
        }
        c.golf?.let { drawGolf(canvas, it) }
        c.four?.let { drawFour(canvas, it) }
        c.title?.let { drawText(canvas, centerX, c.textY, it, c.subtitle, c.good) }
    }

    private fun drawGolf(canvas: Canvas, g: GolfDrawing) {
        if (g.next.size > 1) {
            val line = pathOf(g.next)
            canvas.drawPath(line, nextShadow)
            canvas.drawPath(line, next)
        }

        // Only a thin line where the white arrow will be: the arrow must stay visible, for the
        // player and for AimReader.
        val (from, to) = g.shot
        val angle = atan2(to.y - from.y, to.x - from.x)
        val leg = hypot(to.x - from.x, to.y - from.y)
        val arrow = hypot(g.target.x - from.x, g.target.y - from.y)
        fun along(distance: Float) = PointF(from.x + distance * cos(angle), from.y + distance * sin(angle))
        val start = along(g.ballRadius + 12f)
        val end = along(arrow)
        canvas.drawLine(start.x, start.y, end.x, end.y, guide)
        val afterTarget = arrow + TARGET_RADIUS + 8f
        val rest = if (leg > afterTarget) listOf(along(afterTarget)) + g.shot.drop(1) else g.shot.drop(1)
        if (rest.size > 1) {
            val line = pathOf(rest)
            canvas.drawPath(line, pathShadow)
            canvas.drawPath(line, path)
        }
        if (g.stops) canvas.drawCircle(g.shot.last().x, g.shot.last().y, 18f, path)

        canvas.drawCircle(from.x, from.y, g.ballRadius + 10f, ballRing)
        // Open on the side the arrow comes from.
        val opening = angle * 180 / PI.toFloat() + 180f
        val r = TARGET_RADIUS
        val box = RectF(g.target.x - r, g.target.y - r, g.target.x + r, g.target.y + r)
        canvas.drawArc(box, opening + 45f, 270f, false, targetShadow)
        canvas.drawArc(box, opening + 45f, 270f, false, if (g.aligned) targetGood else target)
    }

    private fun drawFour(canvas: Canvas, f: FourDrawing) {
        val r = f.cellRadius
        for (x in f.avoid) {
            val y = f.gridTop - r * 0.7f
            val s = r * 0.32f
            canvas.drawLine(x - s, y - s, x + s, y + s, cross)
            canvas.drawLine(x - s, y + s, x + s, y - s, cross)
        }
        // A big arrow over the column, and a ring where the piece will land.
        val tip = f.gridTop - r * 0.25f
        canvas.drawPath(Path().apply {
            moveTo(f.landing.x, tip)
            lineTo(f.landing.x - r * 0.85f, tip - r)
            lineTo(f.landing.x - r * 0.35f, tip - r)
            lineTo(f.landing.x - r * 0.35f, tip - r * 2.1f)
            lineTo(f.landing.x + r * 0.35f, tip - r * 2.1f)
            lineTo(f.landing.x + r * 0.35f, tip - r)
            lineTo(f.landing.x + r * 0.85f, tip - r)
            close()
        }, pick)
        // The middle of the cell stays untouched: this is where pieces are recognized.
        ballRing.strokeWidth = r * 0.22f
        canvas.drawCircle(f.landing.x, f.landing.y, r * 0.95f, ballRing)
        ballRing.strokeWidth = 5f
        for (p in f.mine) canvas.drawCircle(p.x, p.y, r * 0.9f, targetGood)
        for (p in f.theirs) canvas.drawCircle(p.x, p.y, r * 0.9f, cross)
    }

    private fun drawText(canvas: Canvas, x: Float, y: Float, line: String, detail: String?, good: Boolean) {
        title.color = if (good) Color.rgb(90, 255, 120) else Color.WHITE
        val half = maxOf(title.measureText(line), detail?.let { subtitle.measureText(it) } ?: 0f) / 2 + sp(14f)
        val height = if (detail == null) sp(18f) else sp(28f)
        canvas.drawRoundRect(x - half, y - height, x + half, y + height, sp(12f), sp(12f), panel)
        canvas.drawText(line, x, if (detail == null) y + sp(7f) else y - sp(3f), title)
        if (detail != null) canvas.drawText(detail, x, y + sp(16f), subtitle)
    }

    private fun pathOf(points: List<PointF>) = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (p in points.drop(1)) lineTo(p.x, p.y)
    }

    private companion object {
        const val TARGET_RADIUS = 22f
    }
}
