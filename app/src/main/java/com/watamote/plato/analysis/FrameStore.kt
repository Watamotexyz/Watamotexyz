package com.watamote.plato.analysis

import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.max

/**
 * Holds the most recent downscaled frame as a flat ARGB array so any thread
 * (overlay touch handler, capture analyzer) can sample colors or track the ball
 * without passing Bitmaps around.
 *
 * Coordinates used by callers are always in full-screen pixels; this store maps
 * them to the downscaled grid via [scale] (fullPixel = downscaledPixel * scale).
 */
object FrameStore {
    @Volatile private var pixels: IntArray? = null
    @Volatile var w: Int = 0; private set
    @Volatile var h: Int = 0; private set
    @Volatile var scale: Float = 1f; private set

    fun update(src: IntArray, width: Int, height: Int, sc: Float) {
        pixels = src
        w = width; h = height; scale = sc
    }

    fun clear() { pixels = null; w = 0; h = 0 }

    /** Average color in a small box around a full-screen point, or null if no frame. */
    fun sampleColor(fullX: Float, fullY: Float, boxFull: Float = 14f): Int? {
        val p = pixels ?: return null
        val cx = (fullX / scale).toInt()
        val cy = (fullY / scale).toInt()
        val rad = max(1, (boxFull / scale).toInt())
        var rs = 0L; var gs = 0L; var bs = 0L; var n = 0
        for (y in (cy - rad)..(cy + rad)) {
            if (y < 0 || y >= h) continue
            for (x in (cx - rad)..(cx + rad)) {
                if (x < 0 || x >= w) continue
                val c = p[y * w + x]
                rs += (c shr 16) and 0xff
                gs += (c shr 8) and 0xff
                bs += c and 0xff
                n++
            }
        }
        if (n == 0) return null
        return (0xff shl 24) or
            (((rs / n).toInt() and 0xff) shl 16) or
            (((gs / n).toInt() and 0xff) shl 8) or
            ((bs / n).toInt() and 0xff)
    }

    /**
     * Track a ball of [targetColor] near [nearFull]: collect downscaled pixels
     * within [tol] of the color and within [searchRadiusFull] of the last point,
     * return their centroid (full-screen coords). Null if the ball isn't found.
     */
    fun trackColor(
        targetColor: Int,
        nearFull: PointF,
        tol: Int = 48,
        searchRadiusFull: Float = 140f
    ): PointF? {
        val p = pixels ?: return null
        val tr = (targetColor shr 16) and 0xff
        val tg = (targetColor shr 8) and 0xff
        val tb = targetColor and 0xff
        val cx = (nearFull.x / scale).toInt()
        val cy = (nearFull.y / scale).toInt()
        val rad = max(2, (searchRadiusFull / scale).toInt())
        var sx = 0L; var sy = 0L; var n = 0
        for (y in (cy - rad)..(cy + rad)) {
            if (y < 0 || y >= h) continue
            for (x in (cx - rad)..(cx + rad)) {
                if (x < 0 || x >= w) continue
                val c = p[y * w + x]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                if (abs(r - tr) + abs(g - tg) + abs(b - tb) <= tol) {
                    sx += x; sy += y; n++
                }
            }
        }
        if (n < 3) return null
        return PointF((sx.toFloat() / n) * scale, (sy.toFloat() / n) * scale)
    }
}
