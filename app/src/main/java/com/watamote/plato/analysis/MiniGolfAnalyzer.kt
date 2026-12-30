package com.watamote.plato.analysis

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight bitmap analysis tuned for Plato's mini-golf style:
 *   - white ball on green playfield
 *   - dark circular hole
 *   - colored walls bounding the course
 *
 * Runs on downscaled frames to stay well under one frame per capture cycle.
 */
class MiniGolfAnalyzer(private val maxDim: Int = 320) {

    data class Detection(
        val ball: PointF?,
        val hole: PointF?,
        val playfieldMask: BooleanArray,
        val maskW: Int,
        val maskH: Int,
        val scale: Float
    )

    fun analyze(src: Bitmap): Detection {
        val scale = max(src.width, src.height).toFloat() / maxDim
        val w = (src.width / scale).toInt().coerceAtLeast(16)
        val h = (src.height / scale).toInt().coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(src, w, h, true)

        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)

        var bestBall: PointF? = null
        var bestBallScore = -1f
        var bestHole: PointF? = null
        var bestHoleScore = -1f

        val mask = BooleanArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val c = pixels[idx]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                mask[idx] = isGreenish(r, g, b)
            }
        }

        // Ball: whitest spot inside the green playfield
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val c = pixels[y * w + x]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                if (r > 215 && g > 215 && b > 215 && abs(r - g) < 20 && abs(g - b) < 20) {
                    if (neighborhoodHasGreen(mask, w, h, x, y, 6)) {
                        val score = (r + g + b).toFloat()
                        if (score > bestBallScore) {
                            bestBallScore = score
                            bestBall = PointF(x * scale, y * scale)
                        }
                    }
                }
            }
        }

        // Hole: darkest circular spot inside green
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val c = pixels[y * w + x]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                if (r < 60 && g < 60 && b < 60) {
                    if (neighborhoodHasGreen(mask, w, h, x, y, 8)) {
                        val score = 300f - (r + g + b)
                        if (score > bestHoleScore) {
                            bestHoleScore = score
                            bestHole = PointF(x * scale, y * scale)
                        }
                    }
                }
            }
        }

        if (small !== src) small.recycle()
        return Detection(bestBall, bestHole, mask, w, h, scale)
    }

    private fun neighborhoodHasGreen(
        mask: BooleanArray, w: Int, h: Int, x: Int, y: Int, radius: Int
    ): Boolean {
        val x0 = max(0, x - radius); val x1 = min(w - 1, x + radius)
        val y0 = max(0, y - radius); val y1 = min(h - 1, y + radius)
        var count = 0
        for (yy in y0..y1) {
            val row = yy * w
            for (xx in x0..x1) {
                if (mask[row + xx]) count++
            }
        }
        return count > (x1 - x0) * (y1 - y0) / 6
    }

    private fun isGreenish(r: Int, g: Int, b: Int): Boolean {
        return g > 70 && g > r + 10 && g > b + 10
    }
}

/**
 * Simple raycast-with-rebounds through a boolean playfield mask.
 * We don't have precise wall geometry yet, so we approximate by walking
 * the ray and reflecting whenever we leave the playfield.
 */
class TrajectoryPlanner {

    fun plan(
        start: PointF,
        target: PointF,
        mask: BooleanArray,
        maskW: Int,
        maskH: Int,
        scale: Float,
        maxBounces: Int = 3
    ): List<PointF> {
        val path = mutableListOf(start)
        var cx = start.x / scale
        var cy = start.y / scale
        val tx = target.x / scale
        val ty = target.y / scale
        var dx = tx - cx
        var dy = ty - cy
        val len = hypot(dx, dy)
        if (len < 1f) return path + target
        dx /= len; dy /= len

        var bounces = 0
        var steps = 0
        val maxSteps = (maskW + maskH) * 2

        while (steps < maxSteps) {
            steps++
            cx += dx
            cy += dy
            val ix = cx.toInt()
            val iy = cy.toInt()

            val closeEnough = hypot((cx - tx), (cy - ty)) < 3f
            if (closeEnough) {
                path += target
                return path
            }
            if (ix !in 0 until maskW || iy !in 0 until maskH) {
                if (bounces >= maxBounces) return path
                // reflect off nearest axis
                if (ix !in 0 until maskW) dx = -dx
                if (iy !in 0 until maskH) dy = -dy
                path += PointF(cx * scale, cy * scale)
                bounces++
                continue
            }
            if (!mask[iy * maskW + ix]) {
                if (bounces >= maxBounces) return path
                // find which axis crossed into non-playfield
                val stepBackX = cx - dx
                val stepBackY = cy - dy
                val onLeftRight = stepBackX.toInt() != ix
                val onTopBottom = stepBackY.toInt() != iy
                if (onLeftRight && !onTopBottom) dx = -dx
                else if (onTopBottom && !onLeftRight) dy = -dy
                else { dx = -dx; dy = -dy }
                path += PointF(cx * scale, cy * scale)
                bounces++
            }
        }
        return path
    }
}
