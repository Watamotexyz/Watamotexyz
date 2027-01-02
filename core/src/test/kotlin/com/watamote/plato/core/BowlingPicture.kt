package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Random

/** Draws a game of bowling as it shows on a phone. Coordinates are those of a screen of 720 x 1640 pixels. */
internal class BowlingPicture(
    private val pins: Map<Int, Pt>,
    private val width: Int = 720, height: Int = 1640,
    private val color: Int = 0x0a5cf3,
    /** Where the ball is, in the lengths of [BowlingLane]: anywhere else than at its place, the camera goes with it. */
    private val ball: Pt = Bowling.START
) {
    private val isWaiting = ball == Bowling.START
    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val lane = if (isWaiting) BowlingLane(360f, 30.3f, 0.3126f, 1148f) else BowlingLane(360f, 68f, 0.318f, 1186f)
    /** How far the camera went. */
    private val gone = if (isWaiting) 0f else ball.y - 1.5f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, 2000f), 0x08080a)
        fill(Rectangle2D.Float(0f, 30f, 720f, 220f), 0xa58a3c)
        fill(Ellipse2D.Float(310f, 140f, 60f, 60f), 0xd21018)
        if (isWaiting) fill(RoundRectangle2D.Float(412f, 178f, 168f, 46f, 46f, 46f), 0x1686ef)
        // Most of the lane, from behind the pins.
        val far = place(Pt(0f, 10.8f)).y
        val near = if (isWaiting) lane.foul else 1640f
        g.paint = GradientPaint(0f, far, Color(0x1c140e), 0f, far + 130, Color(0xc99a62))
        g.fill(shape(listOf(-0.5f to far, 0.5f to far, 0.5f to near, -0.5f to near)))
        val random = Random(4)
        for (i in 0 until 90) {
            val x = -0.5f + random.nextInt(20) / 20f
            val y = far + 130 + random.nextFloat() * (near - far - 200)
            fill(shape(listOf(x to y, x + 0.05f to y, x + 0.05f to y + 60, x to y + 60)), if (random.nextBoolean()) 0xffffff else 0x502800, 22)
        }
        for (i in -3..3) fill(shape(listOf(i * 0.13f - 0.015f to 800f + 20 * kotlin.math.abs(i), i * 0.13f + 0.015f to 800f + 20 * kotlin.math.abs(i), i * 0.13f to 775f + 20 * kotlin.math.abs(i))), 0x78150c)
        if (isWaiting) {
            fill(Rectangle2D.Float(0f, 1147f, 720f, 400f), 0xd0a070)
            fill(Rectangle2D.Float(0f, 1146f, 720f, 6f), 0x170a02)
            for (i in 0 until 9) fill(Rectangle2D.Float(i * 84f + 10, 1152f, 2f, 390f), 0x8a6038)
        }
        fill(Rectangle2D.Float(0f, 1543f, 720f, 200f), 0x171715)
        for (i in pins.keys.sortedDescending()) pin(place(pins.getValue(i)))
        val at = place(ball)
        val r = Bowling.BALL * lane.width(at.y)
        g.paint = RadialGradientPaint(at.x, at.y - 1.5f * r, 1.9f * r, floatArrayOf(0f, 0.3f, 0.45f, 1f), arrayOf(Color(0xffffff), mix(color, 0xffffff, 0.5f), Color(color), mix(color, 0, 0.5f)))
        g.fill(Ellipse2D.Float(at.x - r, at.y - 1.9f * r, 2 * r, 2 * r))
        return Frame(width, image.height, image.getRGB(0, 0, width, image.height, null, 0, width))
    }

    private fun place(p: Pt) = lane.onScreen(Pt(p.x, p.y - gone))

    private fun mix(a: Int, b: Int, part: Float) = Color(
        (a.red + (b.red - a.red) * part).toInt(), (a.green + (b.green - a.green) * part).toInt(), (a.blue + (b.blue - a.blue) * part).toInt()
    )

    /** @param points places across the lane, and lines of the screen */
    private fun shape(points: List<Pair<Float, Float>>) = Path2D.Float().apply {
        for ((i, p) in points.withIndex()) {
            val x = lane.middle + p.first * lane.width(p.second)
            if (i == 0) moveTo(x, p.second) else lineTo(x, p.second)
        }
        closePath()
    }

    private fun pin(foot: Pt) {
        val h = 0.323f * lane.width(foot.y)
        val top = foot.y - h
        fun y(v: Float) = top + v * h
        fun x(u: Float) = foot.x + u * h
        val body = Path2D.Float().apply {
            moveTo(x(0f), y(0f))
            curveTo(x(0.12f), y(0f), x(0.1f), y(0.15f), x(0.065f), y(0.3f))
            curveTo(x(0.06f), y(0.45f), x(0.155f), y(0.5f), x(0.155f), y(0.68f))
            curveTo(x(0.155f), y(0.8f), x(0.12f), y(0.9f), x(0.08f), y(1f))
            lineTo(x(-0.08f), y(1f))
            curveTo(x(-0.12f), y(0.9f), x(-0.155f), y(0.8f), x(-0.155f), y(0.68f))
            curveTo(x(-0.155f), y(0.5f), x(-0.06f), y(0.45f), x(-0.065f), y(0.3f))
            curveTo(x(-0.1f), y(0.15f), x(-0.12f), y(0f), x(0f), y(0f))
            closePath()
        }
        fill(body, 0xe8dab4)
        g.color = Color(0x8a7c5c)
        g.stroke = BasicStroke(0.8f)
        g.draw(body)
        val clip = g.clip
        g.clip(body)
        fill(Path2D.Float().apply { moveTo(x(-0.1f), y(0.24f)); lineTo(x(0f), y(0.16f)); lineTo(x(0.1f), y(0.24f)); lineTo(x(0.1f), y(0.39f)); lineTo(x(-0.1f), y(0.39f)); closePath() }, 0xc80a0a)
        fill(Rectangle2D.Float(x(-0.2f), y(0.415f), 0.4f * h, 0.035f * h), 0xc80a0a)
        fill(Rectangle2D.Float(x(-0.2f), y(0.905f), 0.4f * h, 0.045f * h), 0xc80a0a)
        g.clip = clip
        fill(Ellipse2D.Float(x(-0.025f), y(0.06f), 0.05f * h, 0.05f * h), 0xffffff)
    }

    private fun fill(shape: Shape, color: Int, alpha: Int = 255) {
        g.color = Color(color shr 16 and 255, color shr 8 and 255, color and 255, alpha)
        g.fill(shape)
    }
}
