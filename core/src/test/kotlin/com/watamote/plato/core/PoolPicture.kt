package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Paints a screen of Plato's billiards, as measured on real screenshots. Coordinates are those of a screen 720 wide. */
class PoolPicture(private val width: Int, private val height: Int, private val felt: Color = Color(62, 128, 54), private val random: Random = Random(1)) {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val scale = width / 720f
    private val g = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        transform(AffineTransform.getScaleInstance(scale.toDouble(), scale.toDouble()))
    }

    private fun box(x: Float, y: Float, w: Float, h: Float, c: Color) {
        g.color = c
        g.fill(Rectangle2D.Float(x, y, w, h))
    }

    private fun disc(x: Float, y: Float, r: Float, c: Color) {
        g.color = c
        g.fill(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r))
    }

    fun table(mine: Boolean = true, power: Float = 0f, message: Boolean = false) = apply {
        box(0f, 0f, 720f, 1640f, Color(51, 43, 56))
        box(90f, 384f, 540f, 982f, Color(126, 58, 36))
        box(128f, 423f, 463f, 904.5f, felt.darker())
        box(138f, 433f, 443f, 884.5f, felt)
        for ((x, y) in listOf(133.42f to 427.9f, 585.91f to 427.9f, 133.42f to 1323.04f, 585.91f to 1323.04f)) {
            disc(x, y, 38f, Color(190, 190, 190))
            disc(x, y, 27.3f, Color.BLACK)
        }
        for (x in listOf(120.7f, 598.45f)) {
            disc(x, 875.47f, 30f, Color(200, 200, 200))
            disc(x, 875.47f, 23.2f, Color.BLACK)
        }
        if (mine) {
            box(22f, 868f, 45f, 470f, Color(15, 10, 5))
            for (y in 876 until 1330) {
                val t = (y - 876) / 454f
                val dim = if (power > 0) 1f else 0.38f
                box(30f, y.toFloat(), 30f, 1f, Color((dim * (165 + 90 * minOf(1f, 2 * t))).toInt(), (dim * (210 - 190 * t)).toInt(), (dim * 8).toInt()))
            }
            val tip = 433 + PoolPower.height(power)
            box(41f, tip - 4, 7f, 4f, Color(50, 35, 25))
            box(41f, tip, 7f, 8f, Color(218, 211, 203))
            box(41f, tip + 8, 7f, 1328f - tip - 8, Color(200, 160, 125))
            g.color = Color(16, 128, 232)
            g.fillRoundRect(404, 168, 160, 38, 38, 38)
        }
        if (message) {
            box(25f, 371f, 670f, 50f, Color(22, 27, 30))
            g.color = Color.WHITE
            g.font = g.font.deriveFont(24f)
            g.drawString("Faites glisser la bille blanche pour la placer", 76, 404)
        }
        // The cloth is not even, and a little brighter in the middle.
        for (y in (430 * scale).toInt() until (1320 * scale).toInt()) for (x in (136 * scale).toInt() until (584 * scale).toInt()) {
            val c = Color(image.getRGB(x, y))
            if (c != felt) continue
            val k = (1.25f - 0.35f * hypot((x / scale - 360) / 360, (y / scale - 875) / 480)) * (1 + 0.05f * random.nextFloat())
            image.setRGB(x, y, Color((c.red * k).toInt().coerceAtMost(255), (c.green * k).toInt().coerceAtMost(255), (c.blue * k).toInt().coerceAtMost(255)).rgb)
        }
    }

    /** All of them turned any way. */
    fun balls(balls: PoolBalls) = apply {
        for (b in 0 until PoolTable.BALLS) if (b in balls) ball(b, 138 + balls.x[b], 433 + balls.y[b])
    }

    private fun ball(number: Int, x: Float, y: Float) {
        fun direction(): FloatArray {
            while (true) {
                val d = FloatArray(3) { random.nextFloat() * 2 - 1 }
                val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
                if (l in 0.2f..1f) return FloatArray(3) { d[it] / l }
            }
        }
        fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val disc = direction()
        var axis = direction()
        val k = dot(axis, disc)
        axis = FloatArray(3) { axis[it] - k * disc[it] }.let { a -> val l = sqrt(dot(a, a)); FloatArray(3) { a[it] / l } }
        val base = if (number == 0) Color(250, 248, 243) else COLORS[if (number == 8) 7 else (number - 1) % 8]
        val r = 12.7f
        for (py in ((y - 15) * scale).toInt()..((y + 15) * scale).toInt()) for (px in ((x - 15) * scale).toInt()..((x + 15) * scale).toInt()) {
            val u = ((px + 0.5f) / scale - x) / r
            val v = ((py + 0.5f) / scale - y) / r
            val d = hypot(u, v)
            val cover = ((1.085f - d) * r * scale + 0.5f).coerceIn(0f, 1f)
            if (cover == 0f) continue
            val old = Color(image.getRGB(px, py))
            var red = 20f
            var green = 18f
            var blue = 16f
            if (d < 1) {
                val at = floatArrayOf(u, v, sqrt(1 - d * d))
                val digit = number != 0 && abs(dot(at, disc)) > 0.95f && ((u * 20).toInt() + (v * 20).toInt()) % 3 == 0
                val white = number != 0 && (abs(dot(at, disc)) > 0.88f || number > 8 && abs(dot(at, axis)) > 0.66f)
                val c = if (digit) Color(25, 25, 25) else if (white) Color(238, 236, 232) else base
                val shade = 1 - 0.3f * d * d * d
                val lamp = if (hypot(u + 0.33f, v + 0.36f) < 0.38f) 0.4f else 0f
                val edge = ((1 - d) * r * scale).coerceIn(0f, 1f)
                red = edge * (c.red * shade * (1 - lamp) + 255 * lamp) + (1 - edge) * red
                green = edge * (c.green * shade * (1 - lamp) + 255 * lamp) + (1 - edge) * green
                blue = edge * (c.blue * shade * (1 - lamp) + 255 * lamp) + (1 - edge) * blue
            }
            image.setRGB(px, py, Color((cover * red + (1 - cover) * old.red).toInt(), (cover * green + (1 - cover) * old.green).toInt(), (cover * blue + (1 - cover) * old.blue).toInt()).rgb)
        }
    }

    /** The line of the game from the cue ball to its ring, and the cue stick. */
    fun aim(x: Float, y: Float, angle: Float, run: Float) = apply {
        val c = cos(angle)
        val s = sin(angle)
        val gx = 138 + x + run * c
        val gy = 433 + y + run * s
        for ((w, color) in listOf(5f to Color(15, 20, 15), 3f to Color(255, 253, 245))) {
            g.stroke = BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
            g.color = color
            g.draw(Line2D.Float(138 + x + 13.5f * c, 433 + y + 13.5f * s, gx - 12.5f * c, gy - 12.5f * s))
            g.stroke = BasicStroke(w + 0.5f)
            g.draw(Ellipse2D.Float(gx - 11.5f, gy - 11.5f, 23f, 23f))
        }
        g.stroke = BasicStroke(9f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
        for ((from, to, color) in listOf(Triple(27f, 31f, Color(40, 25, 20)), Triple(31f, 42f, Color(225, 222, 220)), Triple(42f, 420f, Color(205, 165, 130)))) {
            g.color = color
            g.draw(Line2D.Float(138 + x - from * c, 433 + y - from * s, 138 + x - to * c, 433 + y - to * s))
        }
    }

    /** What we draw ourselves for a shot in this direction: see drawPool in the application. */
    fun advice(x: Float, y: Float, angle: Float, run: Float) = apply {
        val c = cos(angle)
        val s = sin(angle)
        val r = PoolTable.RADIUS
        for ((more, color) in listOf(0.12f to Color(30, 30, 30), 0f to Color(25, 95, 255))) {
            g.color = color
            g.stroke = BasicStroke(r * (0.13f + more), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            for (side in listOf(-0.66f * r, 0.66f * r)) g.draw(Line2D.Float(
                138 + x + 1.5f * r * c - side * s, 433 + y + 1.5f * r * s + side * c, 138 + x + (run - 1.3f * r) * c - side * s, 433 + y + (run - 1.3f * r) * s + side * c
            ))
            g.stroke = BasicStroke(r * (0.22f + more))
            val q = r * 1.36f
            g.draw(Ellipse2D.Float(138 + x + run * c - q, 433 + y + run * s - q, 2 * q, 2 * q))
        }
    }

    fun pixels() = IntArray(width * height).also { image.getRGB(0, 0, width, height, it, 0, width) }

    private companion object {
        val COLORS = listOf(
            Color(250, 195, 40), Color(25, 55, 165), Color(250, 45, 40), Color(60, 20, 140), Color(252, 110, 38), Color(33, 84, 10), Color(88, 12, 18), Color(22, 20, 20)
        )
    }
}
