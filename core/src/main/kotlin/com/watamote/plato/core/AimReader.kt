package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The shot being prepared by the player. [angle] in radians, screen axes (y down). */
data class Aim(val angle: Float, val percent: Float)

/** Reads the white arrow the game draws from the ball while the player pulls back. */
object AimReader {
    /** Distance from the ball center to the arrow tip, for a strength in percent. */
    fun tipDistance(percent: Float) = 17.7f + 1.342f * percent

    fun read(f: Frame, ball: Pt): Aim? {
        var bestAngle = 0f
        var bestWhite = 0
        for (i in 0 until 180) {
            val a = i * 2f * PI.toFloat() / 180
            val white = scan(f, ball, a).white
            if (white > bestWhite) {
                bestWhite = white
                bestAngle = a
            }
        }
        if (bestWhite == 0) return null

        // The arrow axis goes through the ball: two rounds of straightening are enough.
        var arrow = scan(f, ball, bestAngle)
        repeat(3) {
            bestAngle += arrow.tilt
            arrow = scan(f, ball, bestAngle)
        }
        if (arrow.end - START < 14) return null
        val percent = (arrow.end + TIP - 17.7f) / 1.342f
        return Aim(atan2(sin(bestAngle), cos(bestAngle)), percent.coerceIn(1f, 100f))
    }

    private class Arrow(val end: Int, val white: Int, val tilt: Float)

    /** Our guide line is drawn over the arrow: see [GUIDE_COLOR]. */
    private fun isGuide(c: Int) = c.red > 200 && c.green > 185 && c.blue < 205 && c.red - c.blue > 45

    /** Follows a white band about 6 px wide outwards from the ball. */
    private fun scan(f: Frame, ball: Pt, angle: Float): Arrow {
        val dx = cos(angle)
        val dy = sin(angle)
        var end = START
        var white = 0
        var moment = 0f
        var weight = 0f
        // Our own line may cross the arrow: a short gap is fine if a real stretch follows it.
        var pendingFrom = 0
        var pendingWhite = 0
        for (t in START until 168) {
            var count = 0
            var guide = 0
            var sum = 0
            for (s in -4..4) {
                val x = (ball.x + dx * t - dy * s).toInt()
                val y = (ball.y + dy * t + dx * s).toInt()
                if (x !in 0 until f.width || y !in 0 until f.height) continue
                val c = f.pixels[y * f.width + x]
                if (minOf(c.red, c.green, c.blue) >= 238) {
                    count++
                    sum += s
                } else if (isGuide(c)) guide++
            }
            if (count < 3 && (count == 0 || count + guide < 4)) {
                pendingFrom = 0
                if (t - end > MAX_GAP) break
                continue
            }
            if (t - end > 2) {
                if (pendingFrom == 0) {
                    pendingFrom = t
                    pendingWhite = 0
                }
                pendingWhite += count
                if (t - pendingFrom < MIN_RESUME) continue
                white += pendingWhite
                pendingFrom = 0
            } else white += count
            end = t
            moment += t * sum.toFloat()
            weight += t.toFloat() * t * count
        }
        return Arrow(end, white, if (weight > 0f) atan(moment / weight) else 0f)
    }

    private const val MAX_GAP = 16
    private const val MIN_RESUME = 7
    /** A yellow no course has; it must stay recognizable when blended with what is under it. */
    val GUIDE_COLOR = argb(255, 235, 0)
    private const val START = 13
    private const val TIP = 3 // the last pixels are too thin to be followed
}
