package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The white arrow of the game.
 * @param angle in radians, screen axes (y down)
 * @param tip distance from the center of the ball to the tip, in frame pixels
 * @param isCut it goes on beyond the edge of the screen
 */
class Arrow(val angle: Float, val tip: Float, val isCut: Boolean)

/** Reads the white arrow the game draws from the ball while the player pulls back. */
object AimReader {
    fun read(f: Frame, ball: Pt): Arrow? {
        val scan = Scan(f, ball)
        var angle = 0f
        var best = 0f
        for (i in 0 until DIRECTIONS) {
            val a = i * 2f * PI.toFloat() / DIRECTIONS
            scan.along(a)
            if (scan.score > best) {
                best = scan.score
                angle = a
            }
        }
        if (best < MIN_SCORE / 2) return null

        // The axis goes through the ball: a few rounds of straightening are enough.
        scan.along(angle)
        repeat(3) {
            angle += scan.tilt
            scan.along(angle)
        }
        if (scan.score < MIN_SCORE) return null
        val edge = (START..LAST).firstOrNull { !f.has(ball.x + cos(angle) * it, ball.y + sin(angle) * it) } ?: (2 * LAST)
        return Arrow(atan2(sin(angle), cos(angle)), minOf(scan.tip, edge.toFloat()), isCut = scan.tip + 4 > edge)
    }

    private fun Frame.has(x: Float, y: Float) = x >= 0 && x < width && y >= 0 && y < height

    /** Looks for the arrow in one direction after the other. */
    private class Scan(private val f: Frame, private val ball: Pt) {
        /** How much the image speaks for an arrow at each distance: on its axis, on 3 pixels and on 5. */
        private val evidence = Array(3) { FloatArray(LAST + 1) }
        /** Sum of the last one so far. */
        private val body = FloatArray(LAST + 1)
        private val whites = IntArray(LAST + 1)
        private val offsets = IntArray(LAST + 1)

        var score = 0f
            private set
        /** Distance from the ball to the tip. */
        var tip = 0f
            private set
        /** How much the arrow leans compared with the direction looked at. */
        var tilt = 0f
            private set

        fun along(angle: Float) {
            score = 0f
            val dx = cos(angle)
            val dy = sin(angle)
            for (t in START..LAST) {
                whites[t] = 0
                offsets[t] = 0
                for (band in evidence) band[t] = 0f
                for (s in -4..4) {
                    val x = ball.x + dx * t - dy * s
                    val y = ball.y + dy * t + dx * s
                    val inside = f.has(x, y)
                    val c = if (inside) f.pixels[y.toInt() * f.width + x.toInt()] else 0
                    val white = minOf(c.red, c.green, c.blue) >= 232
                    if (white) {
                        whites[t]++
                        offsets[t] += s
                    }
                    val told = if (white) FOR else if (!inside || isOurs(c)) HIDDEN else AGAINST
                    for (k in abs(s)..2) evidence[k][t] += told
                }
                body[t] = evidence[2][t] + if (t > START) body[t - 1] else 0f
                if (t == START + 4 && body[t] < 0f) return
            }
            var end = 0
            for (t in START + HEAD.size..LAST) {
                var sum = body[t - HEAD.size]
                for (d in HEAD.indices) if (HEAD[d] >= 0) sum += evidence[HEAD[d]][t - d]
                if (sum > score) {
                    score = sum
                    end = t
                }
            }
            tip = end + 0.3f
            var moment = 0f
            var weight = 0f
            for (t in START..end - 4) {
                moment += t.toFloat() * offsets[t]
                weight += t.toFloat() * t * whites[t]
            }
            tilt = if (weight > 0f) atan(moment / weight) else 0f
        }
    }

    /** Our own drawing tells next to nothing of what is under it. */
    private fun isOurs(c: Int): Boolean {
        val r = c.red
        val g = c.green
        val b = c.blue
        return r > 200 && g > 185 && b < 205 && r - b > 45 || // the path, see [GUIDE_COLOR]
            r > 190 && b > 105 && g < 100 || // where the tip has to be
            g > 190 && r < 130 && b < 150 || // around the ball
            r < 90 && g < 90 && b < 90
    }

    private const val DIRECTIONS = 180
    private const val START = 13
    private const val LAST = 156
    /** The tip seen from its end: on which of the bands of the evidence it is, pixel after pixel. */
    private val HEAD = intArrayOf(-1, 0, 0, 0, 1, 1, 2, 2)
    /** White is likely there without any arrow on some grounds, anything else is unlikely on the arrow. */
    private const val FOR = 1.9f
    private const val AGAINST = -3.3f
    private const val HIDDEN = -0.4f
    private const val MIN_SCORE = 45f
    /** A yellow no course has; it must stay recognizable when blended with what is under it. */
    val GUIDE_COLOR = argb(255, 235, 0)
}
